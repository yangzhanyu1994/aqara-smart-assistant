"""Credential-free Android 35 navigation and V3 reference-size capture."""
import argparse
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

SERIAL = "emulator-5554"
PACKAGE = "com.aqaraassistant.app.m1check"
REMOTE = "/sdcard/aqara-navigation-ci.xml"


def adb(*args, timeout=18):
    return subprocess.check_output(["adb", "-s", SERIAL, *args], timeout=timeout)


def shell(*args, timeout=18):
    return adb("shell", *args, timeout=timeout).decode("utf-8", errors="replace").strip()


def snapshot():
    shell("rm", "-f", REMOTE)
    shell("uiautomator", "dump", REMOTE, timeout=14)
    return ET.fromstring(adb("exec-out", "cat", REMOTE, timeout=5))


def matching(root, label, exact=False):
    result = []
    for node in root.iter("node"):
        if node.get("package") != PACKAGE:
            continue
        names = [node.get("text", "").strip(), node.get("content-desc", "").strip()]
        if any(value == label if exact else label in value for value in names):
            result.append(node)
    return result


def wait_for(label, exact=False):
    for attempt in range(7):
        try:
            root = snapshot()
            if matching(root, label, exact=exact):
                return root
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        if attempt < 6:
            time.sleep(2)
    raise SystemExit(f"Expected screen label not found: {label}")


def tap_label(root, label):
    centers = set()
    for node in matching(root, label, exact=True):
        edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if edges:
            left, top, right, bottom = map(int, edges.groups())
            if 0 <= left < right <= 390 and 0 <= top < bottom <= 860:
                centers.add(((left + right) // 2, (top + bottom) // 2))
    if len(centers) != 1:
        raise SystemExit(f"No unique visible control: {label}")
    x, y = centers.pop()
    shell("input", "tap", str(x), str(y))


def reveal_assistant_card():
    # Reacquire the accessibility tree after the viewport and after each scroll.
    # Some emulator runs already show this card without scrolling on a tall viewport.
    for attempt in range(5):
        try:
            root = snapshot()
            if matching(root, "和家聊聊"):
                return root
            scrolls = []
            for node in root.iter("node"):
                if node.get("package") != PACKAGE or node.get("scrollable") != "true":
                    continue
                edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
                if edges:
                    left, top, right, bottom = map(int, edges.groups())
                    if right - left > 180 and bottom - top > 300:
                        scrolls.append((left, top, right, bottom))
            if not scrolls:
                time.sleep(1)
                continue
            left, top, right, bottom = max(scrolls, key=lambda box: box[3] - box[1])
            x = (left + right) // 2
            span = bottom - top
            shell("input", "swipe", str(x), str(bottom - span // 6), str(top + span // 5), "520")
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        time.sleep(1)
    raise SystemExit("V3 assistant card not visible after scrolling the primary home pane.")


def capture_png(expected=None):
    deadline = time.monotonic() + 16
    info = None
    while time.monotonic() < deadline:
        png = adb("exec-out", "screencap", "-p", timeout=5)
        if png.startswith(b"\x89PNG\r\n\x1a\n") and len(png) >= 33 and png[12:16] == b"IHDR":
            info = (int.from_bytes(png[16:20], "big"), int.from_bytes(png[20:24], "big"))
            if expected is None or info == expected:
                return png
        time.sleep(1)
    raise SystemExit(f"Screenshot size observed={info}; required={expected}; wm={shell('wm', 'size')}")


def verify_unconfigured_voice():
    inactive = wait_for("开始语音", exact=True)
    # A disabled control still has bounds. Attempt an actual tap without granting permission or keys.
    tap_label(inactive, "开始语音")
    time.sleep(1)
    held = wait_for("DeepSeek 尚未配置")
    if not matching(held, "开始语音", exact=True) or matching(held, "开始一次云端语音对话"):
        raise SystemExit("A credential-free voice tap changed the assistant into a voice turn.")
    permissions = shell("dumpsys", "package", PACKAGE)
    if re.search(r"android\.permission\.RECORD_AUDIO:\s+granted=true", permissions):
        raise SystemExit("A credential-free voice tap resulted in granted microphone permission.")
    appops = shell("cmd", "appops", "get", PACKAGE, "RECORD_AUDIO")
    if any(re.search(r"(?:\btime=|\baccess=|\brunning\b)", line, re.I)
           for line in appops.splitlines() if line.strip().startswith("RECORD_AUDIO:")):
        raise SystemExit("A credential-free voice tap accessed the microphone.")
    print("Credential-free voice tap left microphone permission and access unchanged.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--assistant", choices=("placeholder", "deepseek"))
    parser.add_argument("--cold-start-only", action="store_true")
    parser.add_argument("--check-voice-deny", action="store_true")
    options = parser.parse_args()
    if shell("getprop", "ro.kernel.qemu") != "1":
        raise SystemExit("This check must run on the isolated Android emulator.")
    if options.cold_start_only:
        path = Path(os.environ["RUNNER_TEMP"], "aqara-v3-empty-home.png")
        try:
            wait_for("未连接家庭", exact=True)
        except SystemExit:
            # Fresh emulator only: preserve actual UI, without dumping any text to logs.
            try:
                path.write_bytes(capture_png())
                root = snapshot()
                packages = sorted({n.get("package", "") for n in root.iter("node") if n.get("package")})
                print(f"Accessibility packages on failure: {packages}", flush=True)
            except (SystemExit, subprocess.SubprocessError, ET.ParseError):
                print("Accessibility/screen snapshot unavailable on failure.", flush=True)
            raise
        path.write_bytes(capture_png())
        print("Verified the cold-start unconfigured home label.")
        return
    if not options.assistant:
        parser.error("--assistant is required for navigation")
    shell("svc", "wifi", "disable")
    shell("svc", "data", "disable")
    try:
        wait_for("未连接家庭", exact=True)
        png = capture_png((390, 860))
        Path(os.environ["RUNNER_TEMP"], "aqara-v3-home-390x860.png").write_bytes(png)
        home = reveal_assistant_card()
        tap_label(home, "我的")
        settings = wait_for("AI 模型与 API")
        tap_label(settings, "家")
        home = wait_for("未连接家庭", exact=True)
        tap_label(home, "AI")
        if options.assistant == "deepseek":
            ui = wait_for("DeepSeek 尚未配置")
            if any(
                node.get("package") == PACKAGE
                and node.get("enabled") == "true"
                and node.get("class", "").endswith("EditText")
                for node in ui.iter("node")
            ):
                raise SystemExit("Assistant exposes an editable composer without a credential.")
            if options.check_voice_deny:
                verify_unconfigured_voice()
            shell("input", "keyevent", "4")
        else:
            assistant = wait_for("AI 对话与语音服务尚未接入", exact=True)
            tap_label(assistant, "家")
        wait_for("未连接家庭", exact=True)
        pid = shell("pidof", PACKAGE)
        if not pid.isdigit() or b"FATAL EXCEPTION" in adb("logcat", "--pid=" + pid, "-d", "-v", "brief"):
            raise SystemExit("The app did not survive V3 navigation.")
        print("Verified credential-free V3 scrolling, settings, and assistant navigation.")
    finally:
        shell("rm", "-f", REMOTE)


if __name__ == "__main__":
    main()
