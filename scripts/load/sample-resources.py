#!/usr/bin/env python3
"""Sample a disposable Tomato stack. No credentials or request bodies are recorded."""
import argparse
import json
import subprocess
import time
import urllib.request
from pathlib import Path


def command(*args):
    return subprocess.run(args, capture_output=True, text=True, check=True, timeout=20).stdout.strip()


def sample(args):
    result = {"time": time.time(), "unavailable": []}

    def collect(name, action):
        try:
            result[name] = action()
        except (OSError, ValueError, KeyError, subprocess.SubprocessError) as error:
            result["unavailable"].append({"metric": name, "error": type(error).__name__})

    names = [args.app, args.db, args.redis, args.rabbit]
    collect("containers", lambda: [json.loads(line) for line in command(
        "docker", "stats", "--no-stream", "--format", "{{json .}}", *names).splitlines()])
    collect("postgres", lambda: json.loads(command(
        "docker", "exec", args.db, "psql", "-U", args.db_user, "-d", args.db_name, "-tAc",
        """select json_build_object('connections',(select count(*) from pg_stat_activity where datname=current_database()),
        'waitingLocks',(select count(*) from pg_locks l join pg_stat_activity a on a.pid=l.pid
        where a.datname=current_database() and not l.granted),'commits',xact_commit,'rollbacks',xact_rollback,
        'blocksRead',blks_read,'cacheHits',blks_hit,'deadlocks',deadlocks)
        from pg_stat_database where datname=current_database()""")))
    collect("redisInfo", lambda: dict(line.split(":", 1) for line in command(
        "docker", "exec", args.redis, "redis-cli", "INFO", "memory", "cpu", "stats"
    ).splitlines() if ":" in line and not line.startswith("#")))
    collect("rabbitQueues", lambda: command("docker", "exec", "--user", "rabbitmq", args.rabbit,
        "rabbitmqctl", "list_queues", "name", "messages_ready", "messages_unacknowledged",
        "consumers", "--formatter", "json"))

    def jvm_process():
        lines = command("docker", "exec", args.app, "jstat", "-gc", "1", "1", "1").splitlines()
        values = {key: float(value) for key, value in zip(lines[0].split(), lines[1].split())}
        status = command("docker", "exec", args.app, "cat", "/proc/1/status")
        values["threads"] = int(next(line.split()[1] for line in status.splitlines() if line.startswith("Threads:")))
        return values

    collect("jvmProcess", jvm_process)

    def metrics():
        values = {}
        for name in ("process.cpu.usage", "jvm.memory.used", "jvm.gc.pause", "jvm.threads.live",
                     "hikaricp.connections.active", "hikaricp.connections.pending"):
            with urllib.request.urlopen(args.url.rstrip("/") + "/actuator/metrics/" + name, timeout=5) as response:
                values[name] = json.load(response)["measurements"]
        return values

    collect("jvm", metrics)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("app", "db", "redis", "rabbit", "url", "db-user", "db-name", "output"):
        parser.add_argument("--" + name, required=True)
    parser.add_argument("--samples", type=int, default=3)
    parser.add_argument("--interval", type=float, default=2)
    args = parser.parse_args()
    if args.samples < 1 or args.interval < 0:
        parser.error("samples must be positive and interval nonnegative")
    if not all(name.startswith("tomato-test-") for name in (args.app, args.db, args.redis, args.rabbit)):
        parser.error("all containers must be disposable tomato-test containers")
    observations = []
    for index in range(args.samples):
        observations.append(sample(args))
        if index + 1 < args.samples:
            time.sleep(args.interval)
    Path(args.output).write_text(json.dumps(observations, indent=2), encoding="utf-8")
    print(f"Recorded {len(observations)} resource samples")


if __name__ == "__main__":
    main()
