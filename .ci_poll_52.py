import subprocess
import time

old = {"symengine-probe-51071995460"}
seen = set()
for i in range(90):
    try:
        out = subprocess.check_output(["git", "ls-remote", "--heads", "origin"], text=True, timeout=30)
    except Exception as e:
        print("ERR", e, flush=True)
        time.sleep(20)
        continue
    names = [line.split("\t")[1].split("/")[-1] for line in out.splitlines() if "\t" in line]
    new = [
        n for n in names
        if (n.startswith("native-success-") or n.startswith("native-failure-") or n.startswith("symengine-probe-"))
        and n not in old
    ]
    for n in new:
        if n not in seen:
            seen.add(n)
            print("NEW", n, flush=True)
    if any(n.startswith("native-success-") or n.startswith("native-failure-") for n in new) and any(
        n.startswith("symengine-probe-") for n in new
    ):
        print("DONE", flush=True)
        break
    time.sleep(20)
