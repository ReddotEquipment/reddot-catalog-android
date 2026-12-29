"""Verify the installed fixture APK. Pass --parity for the offline and comparison flow."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ACTIVITY = "com.reddot.catalogfixture/com.reddot.cataloglive.FixtureActivity"


def adb(*args):
    return subprocess.check_output(["adb", *args])


def visible():
    adb("shell", "uiautomator", "dump", "/sdcard/reddot-fixture-window.xml")
    tree = ET.fromstring(adb("exec-out", "cat", "/sdcard/reddot-fixture-window.xml"))
    result = {}
    for node in tree.iter("node"):
        name = node.get("text") or node.get("content-desc")
        if not name:
            continue
        left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
        if right > left and bottom > top and node.get("enabled") == "true":
            result.setdefault(name, ((left + right) // 2, (top + bottom) // 2))
    return result


def expect(*names, absent=()):
    deadline = time.monotonic() + 25
    while True:
        try:
            labels = visible()
            if all(name in labels for name in names) and all(name not in labels for name in absent):
                return labels
        except (subprocess.CalledProcessError, ET.ParseError):
            labels = {}
        if time.monotonic() >= deadline:
            raise AssertionError(f"Missing {names!r}. Visible: {tuple(labels)!r}")
        time.sleep(.3)


def tap(name):
    x, y = expect(name)[name]
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(.35)


def reopen():
    adb("shell", "input", "keyevent", "3")
    time.sleep(.7)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)


def parity():
    """Drive the real WebView with the bundled test script; check native rendering via UI."""
    for check in ("save", "read", "remove"):
        scenario = "parity" if check == "save" else "offline"
        adb("shell", "am", "start", "-S", "-W", "-n", ACTIVITY,
            "--es", "scenario", scenario, "--es", "check", check)
        pid = adb("shell", "pidof", ACTIVITY.split("/")[0]).decode().strip()
        deadline = time.monotonic() + 35
        while True:
            lines = adb("logcat", "-d", "--pid=" + pid, "-v", "raw",
                        "ReddotCheck:I", "ReddotLive:I", "*:S").decode(errors="replace")
            if "FAIL: " in lines or time.monotonic() >= deadline:
                raise AssertionError(f"Fixture {check} failed:\n{lines[-2000:]}")
            if check == "read":
                if "PDF rendered page 1/2" in lines:
                    expect("Page 1 of 2", "Next")
                    tap("Next")
                    expect("Page 2 of 2", "Previous")
                    break
            elif "DONE: " + check in lines:
                break
            time.sleep(.3)
        for message in lines.splitlines():
            if message.startswith("PASS: "):
                print(message, flush=True)
        print(f"PASS: {check} offline PDF", flush=True)


def main():
    adb("shell", "am", "start", "-S", "-n", ACTIVITY)
    labels = expect("1 product", "FX100", absent=("Refresh", "Retry"))
    for absent in ("Reach Trucks", "FX200", "Promotion only"):
        assert absent not in labels
    reopen()
    expect("Reach Trucks", "2 products", "FX200", absent=("Refresh", "Retry"))
    tap("Reach Trucks")
    expect("1 product", "RT200")
    tap("Lithium Pallet Truck")
    expect("2 products", "FX200")
    print("PASS: new category, new product on page 2, deduplication, recommendation excluded.", flush=True)

    reopen()
    expect("Retry", "2 products", "FX200")
    print("PASS: HTTP 403 kept the last complete product list and displayed Retry.", flush=True)
    for case in ("empty page 2", "changed card", "timeout"):
        tap("Retry")
        expect("Retry", "2 products", "FX200")
        print(f"PASS: {case} kept the last complete product list and displayed Retry.", flush=True)
    tap("Retry")
    expect("2 products", "FX200", absent=("Refresh", "Retry"))
    print("PASS: a successful retry clears the error.", flush=True)


if __name__ == "__main__":
    if sys.argv[1:] == ["--parity"]:
        parity()
    else:
        main()
