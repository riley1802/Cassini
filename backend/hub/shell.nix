# The hub's test environment, the same as Nix-forge's hub check: nixos-26.05
# at the revision Nix-forge pins (flake.lock, Dec 3 2026), the same Python
# packages, and that release's default Postgres, which is the desktop's.
#
#   nix-shell backend/hub/shell.nix --run 'cd backend/hub && python3 -m pytest -q'
{
  pkgs ? import (builtins.fetchTarball {
    url = "https://github.com/NixOS/nixpkgs/archive/4533d9293756b63904b7238acb84ac8fe4c8c2c4.tar.gz";
    sha256 = "sha256-tbS0Ebx2PiA1FRW8mt8oejR0qMXmziJmPaU1d4kYY9g=";
  }) { },
}:
pkgs.mkShellNoCC {
  packages = [
    (pkgs.python3.withPackages (ps: [
      ps.asyncpg
      ps.fastapi
      ps.httpx
      ps.pytest
      ps.pytest-asyncio
      ps.uvicorn
      ps.webauthn
      ps.websockets
    ]))
    pkgs.postgresql
  ];
}
