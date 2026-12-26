"""Create a private environment file for local use, without overwriting existing credentials."""
from argparse import ArgumentParser
from pathlib import Path
import os
import secrets

parser = ArgumentParser()
parser.add_argument("--demo", action="store_true", help="Allow public sign-in to all demo accounts")
parser.add_argument("--eval", action="store_true", help="Enable the evaluation fixture and known signing key")
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
values = dict(line.split("=", 1) for line in (root/".env.example").read_text().splitlines() if "=" in line)
for key in ["DATABASE_PASSWORD", "RABBITMQ_PASSWORD", "JWT_SECRET", "DEMO_PASSWORD"]:
    values[key] = secrets.token_hex(32)
values["DEMO_ENABLED"] = str(args.demo).lower()
values["EVAL_ENABLED"] = str(args.eval).lower()
if args.eval:
    # Keep short, CPU-limited evaluation runs from spending the burst on JIT work.
    # Quote the value for both Compose env_file and the README shell commands.
    values["JAVA_TOOL_OPTIONS"] = '"-Xmx700m -XX:TieredStopAtLevel=1 -XX:+UseSerialGC"'
else:
    values["WEBHOOK_SECRET"] = secrets.token_hex(32)
with os.fdopen(os.open(root/".env", os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w") as f:
    for k,v in values.items():
        f.write(f"{k}={v}\n")
print("Created .env with private credentials. Review the flags before exposing the service.")
