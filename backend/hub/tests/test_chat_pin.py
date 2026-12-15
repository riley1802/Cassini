"""chat.py's PIN prompt: catches anything that isn't 4 digits before it reaches the hub."""
import importlib.util
import pathlib

spec = importlib.util.spec_from_file_location("chat", pathlib.Path(__file__).parents[1] / "chat.py")
chat = importlib.util.module_from_spec(spec)
spec.loader.exec_module(chat)


def test_four_digits_pass():
    assert chat.pin_problem("0427") is None


def test_not_four_digits_named():
    # "\x1b[D" is what the number pad sends with Num Lock off.
    for bad in ("", "123", "12345", " 1234", "1234 ", "\x1b[D\x1b[A12", "１２３４", "12a4"):
        assert "Num Lock" in chat.pin_problem(bad), repr(bad)


def test_ask_pin_asks_again(capsys):
    answers = iter(["\x1b[D\x1b[D", "98", "9876"])
    assert chat.ask_pin("PIN: ", read=lambda _: next(answers)) == "9876"
    assert capsys.readouterr().out.count("Num Lock") == 2
