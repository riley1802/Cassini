"""Phone-or-Flint message router (services/message-router).

A SetFit classifier: a small sentence-embedding model, fine-tuned on
example messages, with a logistic-regression head. A message goes in,
"phone" or "flint" comes out with a confidence.

  router.py train   train a model on examples.toml (+ corrections), score
                    it on the held-out [test] set, and swap it in only if
                    it scores at least as well as the running model.
  router.py compare train several base models once and write their scores
                    side by side (for picking the base model). Swaps nothing.
  router.py serve   the HTTP service on loopback:
                      POST /route     {"text": "..."} -> {"route", "confidence", "ms", "model"}
                      POST /feedback  {"text": "...", "route": "phone"|"flint"}
                      GET  /health    the running model and its test score

State directory layout (--state):
  current -> models/<id>    the model the service answers with
  models/<id>/              SetFit model + metrics.json
  corrections.jsonl         thumbs-up/down corrections, one JSON per line
  compare/<run>/            results of `compare`
  last-train.json           what the last nightly run did (a model that
                            scored lower is deleted; its misses are here)
"""

import argparse
import hashlib
import json
import os
import resource
import shutil
import statistics
import sys
import threading
import time
import tomllib
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

LABELS = ["phone", "flint"]
MAX_TEXT = 4000
KEEP_MODELS = 3


def log(*parts):
    print(f"[{datetime.now().isoformat(timespec='seconds')}]", *parts, flush=True)


def norm(text):
    return " ".join(text.lower().split())


def write_json(path, data):
    tmp = Path(str(path) + ".tmp")
    tmp.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n")
    os.replace(tmp, path)


# ---------------------------------------------------------------- data


def load_data(examples_path, corrections_path):
    """Train and test lists of (text, label). Test texts never train."""
    raw = tomllib.loads(Path(examples_path).read_text())
    test = [(t, r) for r in LABELS for t in raw["test"][r]]
    held_out = {norm(t) for t, _ in test}

    train = [(t, r) for r in LABELS for t in raw["train"][r]]
    n_corrections = 0
    if corrections_path and Path(corrections_path).exists():
        for line in Path(corrections_path).read_text().splitlines():
            try:
                c = json.loads(line)
            except json.JSONDecodeError:
                continue
            if c.get("route") in LABELS and isinstance(c.get("text"), str):
                train.append((c["text"], c["route"]))
                n_corrections += 1

    # Last word wins for a repeated text (a correction overrides an
    # example), and nothing that is in the test set is trained on.
    by_text = {}
    for text, label in train:
        if norm(text) not in held_out:
            by_text[norm(text)] = (text.strip(), label)
    train = list(by_text.values())
    return train, test, n_corrections


def data_hash(base, train, test):
    h = hashlib.sha256()
    h.update(json.dumps([base, sorted(train), sorted(test)]).encode())
    return h.hexdigest()


# ---------------------------------------------------------------- model


def load_model(path):
    from setfit import SetFitModel

    model = SetFitModel.from_pretrained(str(path), local_files_only=True)
    model.to("cpu")
    return model


def classify(model, texts):
    """(label, confidence) per text."""
    probs = model.predict_proba(texts, as_numpy=True)
    out = []
    for p in probs:
        i = int(p.argmax())
        out.append((LABELS[i], float(p[i])))
    return out


def score(model, test):
    """Accuracy on the held-out set, per route, and the misses."""
    preds = classify(model, [t for t, _ in test])
    misses = []
    right = {r: 0 for r in LABELS}
    total = {r: 0 for r in LABELS}
    for (text, label), (pred, conf) in zip(test, preds):
        total[label] += 1
        if pred == label:
            right[label] += 1
        else:
            misses.append({"text": text, "expected": label, "got": pred, "confidence": round(conf, 3)})
    per_route = {r: round(right[r] / total[r], 4) for r in LABELS}
    return {
        "accuracy": round(sum(right.values()) / len(test), 4),
        "balanced_accuracy": round(statistics.mean(per_route.values()), 4),
        "per_route": per_route,
        "test_size": len(test),
        "test_per_route": total,
        "misses": sorted(misses, key=lambda m: -m["confidence"]),
    }


def time_single(model, test, threads):
    """Milliseconds to route one message at a time, as the service does."""
    import torch

    torch.set_num_threads(threads)
    texts = [t for t, _ in test]
    classify(model, texts[:3])  # warm up
    ms = []
    for text in texts:
        start = time.perf_counter()
        classify(model, [text])
        ms.append((time.perf_counter() - start) * 1000)
    ms.sort()
    return {
        "threads": threads,
        "median_ms": round(statistics.median(ms), 2),
        "p95_ms": round(ms[int(len(ms) * 0.95) - 1], 2),
        "max_ms": round(ms[-1], 2),
    }


def train_one(base, revision, train, test, out_dir, steps_per_example, batch_size, seed):
    """Train a SetFit model on train, save it to out_dir, return its metrics."""
    from datasets import Dataset
    from huggingface_hub import model_info
    from setfit import SetFitModel, Trainer, TrainingArguments

    import torch

    torch.set_num_threads(max(1, os.cpu_count() or 1))
    commit = None
    try:
        commit = model_info(base, revision=revision).sha
    except Exception as e:  # offline: the cached copy is used
        log(f"could not look up {base}@{revision} ({e.__class__.__name__}); using the cache")

    start = time.perf_counter()
    model = SetFitModel.from_pretrained(base, revision=revision, labels=LABELS)
    # SetFit's trainer writes checkpoints; keep them out of the state
    # directory and delete them once the model is saved.
    scratch = out_dir.parent / f".{out_dir.name}.checkpoints"
    args = TrainingArguments(
        output_dir=str(scratch),
        batch_size=batch_size,
        num_epochs=1,
        num_iterations=steps_per_example,
        seed=seed,
        report_to="none",
        show_progress_bar=False,
    )
    dataset = Dataset.from_dict(
        {"text": [t for t, _ in train], "label": [LABELS.index(r) for _, r in train]}
    )
    Trainer(model=model, args=args, train_dataset=dataset).train()
    train_seconds = round(time.perf_counter() - start, 1)
    model.to("cpu")

    shutil.rmtree(scratch, ignore_errors=True)
    out_dir.mkdir(parents=True)
    model.save_pretrained(str(out_dir))
    model = load_model(out_dir)  # score what was saved, not what is in memory
    metrics = score(model, test)
    metrics.update(
        {
            "base_model": base,
            "base_revision": revision,
            "base_commit": commit,
            "train_size": len(train),
            "train_seconds": train_seconds,
            "latency": time_single(model, test, threads=2),
            "peak_rss_mb": round(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024),
            "trained_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        }
    )
    return metrics


# ---------------------------------------------------------------- train


def cmd_train(a):
    state = Path(a.state)
    models = state / "models"
    models.mkdir(parents=True, exist_ok=True)
    current = state / "current"

    # Left by the first run, before checkpoints moved to a scratch folder.
    shutil.rmtree(state / "checkpoints", ignore_errors=True)

    train, test, n_corrections = load_data(a.examples, state / "corrections.jsonl")
    digest = data_hash(a.base, train, test)
    log(f"train {len(train)} messages ({n_corrections} corrections), test {len(test)}, base {a.base}")

    cur_metrics = None
    if current.exists():
        cur_metrics = json.loads((current / "metrics.json").read_text())
        if cur_metrics.get("data_hash") == digest and not a.force:
            log("no new examples or corrections since the running model; keeping it")
            write_json(state / "last-train.json", {
                "at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
                "result": "skipped: nothing new",
                "running": current.resolve().name,
            })
            return 0

    model_id = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    out = models / model_id
    metrics = train_one(a.base, a.revision, train, test, out, a.steps, a.batch_size, a.seed)
    metrics.update({"id": model_id, "data_hash": digest, "corrections": n_corrections})
    log(f"new model {model_id}: accuracy {metrics['accuracy']} on {len(test)} held-out messages")

    # The no-worse guard. The running model is scored again on today's test
    # set, since the test set can change between runs.
    decision = {"at": metrics["trained_at"], "new": model_id, "new_accuracy": metrics["accuracy"]}
    swap = True
    if current.exists():
        old = load_model(current)
        old_score = score(old, test)["accuracy"]
        decision.update({"running": current.resolve().name, "running_accuracy": old_score})
        swap = metrics["accuracy"] >= old_score
        log(f"running model {current.resolve().name}: accuracy {old_score} on the same test set")
    metrics["swapped_in"] = swap
    write_json(out / "metrics.json", metrics)

    if swap:
        tmp = state / "current.tmp"
        if tmp.is_symlink() or tmp.exists():
            tmp.unlink()
        os.symlink(Path("models") / model_id, tmp)
        os.replace(tmp, current)  # atomic; the service picks it up by itself
        decision["result"] = "swapped in"
        log(f"swapped in {model_id}")
    else:
        decision["result"] = "kept the running model (new one scored lower)"
        decision["new_misses"] = metrics["misses"]
        shutil.rmtree(out)  # a model that lost is not kept
        log("new model scored lower; kept the running one")
    write_json(state / "last-train.json", decision)

    # Keep the running model and the newest few swapped-in ones.
    running = current.resolve().name if current.exists() else None
    for old_dir in sorted(d for d in models.iterdir() if not d.name.startswith("."))[:-KEEP_MODELS]:
        if old_dir.name != running:
            shutil.rmtree(old_dir)
    return 0


def cmd_compare(a):
    out = Path(a.state) / "compare" / a.run
    if (out / "summary.json").exists():
        log(f"compare run {a.run} already done")
        return 0
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    train, test, _ = load_data(a.examples, None)
    current = Path(a.state) / "current" / "metrics.json"
    running = json.loads(current.read_text()) if current.exists() else {}
    summary = []
    for base in a.base:
        name = base.replace("/", "--")
        try:
            if running.get("data_hash") == data_hash(base, train, test):
                # The running model is this base on these same examples:
                # reuse its scores instead of training it a second time.
                log(f"compare: {base} is the running model; reusing its scores")
                m = running
                (out / name).mkdir(exist_ok=True)
            else:
                log(f"compare: training {base}")
                m = train_one(base, "main", train, test, out / name, a.steps, a.batch_size, a.seed)
            write_json(out / name / "metrics.json", m)
            summary.append({k: m[k] for k in (
                "base_model", "base_commit", "accuracy", "balanced_accuracy", "per_route",
                "train_seconds", "latency", "peak_rss_mb")} | {"misses": m["misses"][:8]})
            log(f"compare: {base} accuracy {m['accuracy']}, {m['latency']['median_ms']} ms")
        except Exception as e:
            log(f"compare: {base} failed: {e!r}")
            summary.append({"base_model": base, "error": repr(e)})
        # Keep only the scores; the models themselves are not used.
        for sub in (out / name).glob("*"):
            if sub.name != "metrics.json":
                shutil.rmtree(sub) if sub.is_dir() else sub.unlink()
    write_json(out / "summary.json", {"test_size": len(test), "train_size": len(train), "results": summary})
    return 0


# ---------------------------------------------------------------- serve


class Router:
    def __init__(self, state):
        self.state = Path(state)
        self.current = self.state / "current"
        self.lock = threading.Lock()
        self.model = None
        self.model_id = None
        self.metrics = {}

    def get(self):
        """The model the `current` link points at, reloaded when it moves."""
        try:
            target = os.readlink(self.current)
        except FileNotFoundError:
            return None
        if target != self.model_id:
            with self.lock:
                if target != self.model_id:
                    path = self.state / target
                    self.model = load_model(path)
                    self.metrics = json.loads((path / "metrics.json").read_text())
                    self.model_id = target
                    log(f"serving {target}")
        return self.model


def make_handler(router, corrections):
    write_lock = threading.Lock()

    class Handler(BaseHTTPRequestHandler):
        server_version = "message-router"

        def log_message(self, fmt, *args):
            pass  # requests are not logged: they are Riley's messages

        def send(self, code, body):
            data = json.dumps(body).encode()
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def body(self):
            n = int(self.headers.get("Content-Length") or 0)
            if n <= 0 or n > 64 * 1024:
                return None
            try:
                data = json.loads(self.rfile.read(n))
            except (json.JSONDecodeError, UnicodeDecodeError):
                return None
            text = data.get("text") if isinstance(data, dict) else None
            if not isinstance(text, str) or not text.strip() or len(text) > MAX_TEXT:
                return None
            return data

        def do_GET(self):
            if self.path != "/health":
                return self.send(404, {"error": "not found"})
            model = router.get()
            m = router.metrics
            self.send(200 if model else 503, {
                "ok": model is not None,
                "model": router.model_id,
                "base_model": m.get("base_model"),
                "accuracy": m.get("accuracy"),
                "test_size": m.get("test_size"),
                "trained_at": m.get("trained_at"),
                "rss_mb": round(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024),
            })

        def do_POST(self):
            if self.path == "/route":
                data = self.body()
                if data is None:
                    return self.send(400, {"error": 'send {"text": "..."}'})
                model = router.get()
                if model is None:
                    return self.send(503, {"error": "no model trained yet"})
                start = time.perf_counter()
                route, conf = classify(model, [data["text"]])[0]
                ms = round((time.perf_counter() - start) * 1000, 2)
                return self.send(200, {"route": route, "confidence": round(conf, 4), "ms": ms, "model": router.model_id})
            if self.path == "/feedback":
                data = self.body()
                if data is None or data.get("route") not in LABELS:
                    return self.send(400, {"error": 'send {"text": "...", "route": "phone"|"flint"}'})
                line = json.dumps({
                    "text": data["text"].strip(),
                    "route": data["route"],
                    "at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
                }, ensure_ascii=False)
                with write_lock, open(corrections, "a") as f:
                    f.write(line + "\n")
                return self.send(200, {"ok": True, "trains": "next nightly retrain"})
            return self.send(404, {"error": "not found"})

    return Handler


def cmd_serve(a):
    import torch

    torch.set_num_threads(a.threads)
    router = Router(a.state)
    router.get()  # load now if there is a model, so the first request is fast
    server = ThreadingHTTPServer((a.host, a.port), make_handler(router, Path(a.state) / "corrections.jsonl"))
    log(f"listening on {a.host}:{a.port}, model {router.model_id or 'none yet'}")
    server.serve_forever()


# ---------------------------------------------------------------- main


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)

    def training(sp):
        sp.add_argument("--examples", required=True)
        sp.add_argument("--state", required=True)
        sp.add_argument("--steps", type=int, default=20, help="contrastive pairs per example (SetFit num_iterations)")
        sp.add_argument("--batch-size", type=int, default=32)
        sp.add_argument("--seed", type=int, default=42)

    t = sub.add_parser("train")
    training(t)
    t.add_argument("--base", required=True)
    t.add_argument("--revision", default="main")
    t.add_argument("--force", action="store_true", help="train even if nothing changed")

    c = sub.add_parser("compare")
    training(c)
    c.add_argument("--run", required=True)
    c.add_argument("--base", nargs="+", required=True)

    s = sub.add_parser("serve")
    s.add_argument("--state", required=True)
    s.add_argument("--host", default="127.0.0.1")
    s.add_argument("--port", type=int, default=8091)
    s.add_argument("--threads", type=int, default=2)

    a = p.parse_args()
    return {"train": cmd_train, "compare": cmd_compare, "serve": cmd_serve}[a.cmd](a)


if __name__ == "__main__":
    sys.exit(main())
