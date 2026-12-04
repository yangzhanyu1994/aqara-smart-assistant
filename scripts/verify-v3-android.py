"""Credential-free Android 35 navigation and V3 reference-size capture."""
import argparse
import os
import re
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

SERIAL = "emulator-5554"
PACKAGE = os.environ.get("AQARA_TEST_PACKAGE", "com.aqaraassistant.app.m1check")
REMOTE = "/sdcard/aqara-navigation-ci.xml"
PICKERS = frozenset({"com.android.documentsui", "com.google.android.documentsui"})


def adb(*args, timeout=18):
    return subprocess.check_output(["adb", "-s", SERIAL, *args], timeout=timeout)


def shell(*args, timeout=18):
    return adb("shell", *args, timeout=timeout).decode("utf-8", errors="replace").strip()


def snapshot():
    shell("rm", "-f", REMOTE)
    shell("uiautomator", "dump", REMOTE, timeout=14)
    return ET.fromstring(adb("exec-out", "cat", REMOTE, timeout=5))


def matching(root, label, exact=False, packages=(PACKAGE,)):
    result = []
    for node in root.iter("node"):
        if node.get("package") not in packages:
            continue
        names = [node.get("text", "").strip(), node.get("content-desc", "").strip()]
        if any(value == label if exact else label in value for value in names):
            result.append(node)
    return result


def wait_for(label, exact=False, packages=(PACKAGE,)):
    for attempt in range(7):
        try:
            root = snapshot()
            if matching(root, label, exact=exact, packages=packages):
                return root
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        if attempt < 6:
            time.sleep(2)
    raise SystemExit(f"Expected screen label not found: {label}")


def tap_label(root, label, packages=(PACKAGE,)):
    centers = set()
    for node in matching(root, label, exact=True, packages=packages):
        edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if edges:
            left, top, right, bottom = map(int, edges.groups())
            if 0 <= left < right <= 390 and 0 <= top < bottom <= 860:
                centers.add(((left + right) // 2, (top + bottom) // 2))
    if len(centers) != 1:
        raise SystemExit(f"No unique visible control: {label}")
    x, y = centers.pop()
    shell("input", "tap", str(x), str(y))


def reveal_home_label(label="和家聊聊"):
    # Reacquire the accessibility tree after the viewport and after each scroll.
    # Some emulator runs already show this card without scrolling on a tall viewport.
    for attempt in range(5):
        try:
            root = snapshot()
            if matching(root, label):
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
    raise SystemExit(f"Expected home entry not visible after scrolling: {label}")


def require_disabled(root, label):
    # Compose may expose the text and its disabled button as separate accessibility nodes.
    parents = {child: node for node in root.iter("node") for child in node}
    controls = matching(root, label, exact=True)
    if not controls:
        raise SystemExit(f"Missing control: {label}")
    for control in controls:
        node = control
        while node is not None and node.get("package") == PACKAGE:
            if node.get("enabled") == "false":
                break
            node = parents.get(node)
        else:
            raise SystemExit(f"Control is enabled when it should be disabled: {label}")


def check_empty_credential_editor(profile):
    tap_label(profile, "家庭连接 · MCP")
    pane = wait_for("家庭连接", exact=True)
    wait_for("Streamable HTTP · 未配置", exact=True)
    tap_label(pane, "Aqara MCP")
    dialog = wait_for("配置 Aqara MCP", exact=True)
    if not matching(dialog, "HTTPS 服务地址") or not matching(dialog, "Bearer Token"):
        raise SystemExit("Aqara credential editor does not expose both fields.")
    require_disabled(dialog, "保存到本机")
    if PACKAGE == "com.aqaraassistant.app.v3preview":
        shell("settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        tap_label(dialog, "HTTPS 服务地址")
        shell("input", "text", "https://fixture.invalid/mcp")
        dialog = wait_for("配置 Aqara MCP", exact=True)
        tap_label(dialog, "Bearer Token")
        shell("input", "text", "FixtureNotAKey")
        ready = wait_for("配置 Aqara MCP", exact=True)
        if not any(n.get("enabled") == "true" for n in matching(ready, "保存到本机", exact=True)):
            raise SystemExit("The Aqara fixture did not populate both input fields.")
        shell("input", "keyevent", "3")
        time.sleep(1)
        components = [line.strip() for line in shell(
            "cmd", "package", "query-activities", "--brief", "-a", "android.intent.action.MAIN",
            "-c", "android.intent.category.LAUNCHER", "-p", PACKAGE,
        ).splitlines() if line.strip().startswith(PACKAGE + "/")]
        if len(components) != 1 or not components[0].endswith("MainActivity"):
            raise SystemExit("V3 Preview did not resolve to a single desktop launcher on resume.")
        shell("am", "start", "-W", "-a", "android.intent.action.MAIN",
              "-c", "android.intent.category.LAUNCHER", "-n", components[0])
        dialog = wait_for("配置 Aqara MCP", exact=True)
        require_disabled(dialog, "保存到本机")
        tap_label(dialog, "Bearer Token")
        shell("input", "text", "FixtureNotAKey")
        dialog = wait_for("配置 Aqara MCP", exact=True)
        if not any(n.get("enabled") == "true" for n in matching(dialog, "保存到本机", exact=True)):
            raise SystemExit("The Aqara draft address did not survive the background switch.")
        print("Verified the protected editor retains its draft URL but clears its token on resume.")
    tap_label(dialog, "取消")
    pane = wait_for("Streamable HTTP · 未配置", exact=True)
    if matching(pane, "配置 Aqara MCP", exact=True):
        raise SystemExit("The credential editor stayed open after cancellation.")
    shell("input", "keyevent", "4")
    profile = wait_for("AI 模型与 API")
    print("Verified blank Aqara credentials cannot be saved and cancellation leaves the provider unconfigured.")
    return profile


def check_empty_execution_history(profile):
    tap_label(profile, "执行记录")
    history = wait_for("暂无执行记录", exact=True)
    if any(
        matching(history, text)
        for text in ("确认成功", "结果未核实", "等待确认", "模型请求", "示例")
    ):
        raise SystemExit("Unconfigured execution history shows an unearned result or example.")
    shell("input", "keyevent", "4")
    print("Verified session-only history starts empty and returns to profile.")
    return wait_for("AI 模型与 API")


def check_empty_gemini_editor(profile):
    tap_label(profile, "AI 模型与 API")
    pane = wait_for("当前文字模型：DeepSeek", exact=True)
    tap_label(pane, "Gemini")
    dialog = wait_for("配置 Gemini", exact=True)
    if not matching(dialog, "Gemini 模型 ID") or not matching(dialog, "API Key"):
        raise SystemExit("Gemini editor does not expose model and local credential fields.")
    require_disabled(dialog, "保存到本机")
    tap_label(dialog, "取消")
    wait_for("当前文字模型：DeepSeek", exact=True)
    shell("input", "keyevent", "4")
    print("Verified an empty Gemini editor cannot save or switch the active text provider.")
    return wait_for("AI 模型与 API")


def check_gemini_fixture_selection(profile):
    # Only synthetic data, only in a disposable emulator. Never submit an AI prompt.
    if shell("settings", "get", "global", "airplane_mode_on") != "1":
        raise SystemExit("The Gemini fixture requires airplane mode.")
    shell("settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
    tap_label(profile, "AI 模型与 API")
    pane = wait_for("当前文字模型：DeepSeek", exact=True)
    tap_label(pane, "Gemini")
    dialog = wait_for("配置 Gemini", exact=True)
    tap_label(dialog, "Gemini 模型 ID")
    shell("input", "text", "gemini-ci-synthetic")
    dialog = wait_for("gemini-ci-synthetic", exact=True)
    require_disabled(dialog, "保存到本机")
    tap_label(dialog, "API Key")
    shell("input", "text", "FixtureKeyNotValidForAnyService")
    dialog = wait_for("配置 Gemini", exact=True)
    active = [node for node in matching(dialog, "保存到本机", exact=True)
              if node.get("enabled") == "true"]
    if not active:
        raise SystemExit("Synthetic Gemini input did not enable Save.")
    # A soft keyboard must not cover where the save action is tapped.
    ime = shell("dumpsys", "input_method")
    if re.search(r"\bmInputShown=true\b", ime):
        shell("input", "keyevent", "4")
        dialog = wait_for("配置 Gemini", exact=True)
    tap_label(dialog, "保存到本机")
    for _ in range(7):
        saved = snapshot()
        if matching(saved, "已保存到本机 · 未验证"):
            break
        if matching(saved, "凭据暂不可用"):
            raise SystemExit("Gemini fixture local encrypted write was unavailable.")
        time.sleep(2)
    else:
        raise SystemExit("Gemini fixture did not save: editor_open=" +
                         str(bool(matching(saved, "配置 Gemini", exact=True))))

    if not matching(saved, "当前文字模型：DeepSeek", exact=True):
        raise SystemExit("Saving a Gemini fixture changed the active text provider automatically.")
    tap_label(saved, "切换文字模型为 Gemini")
    selected = wait_for("当前文字模型：Gemini", exact=True)
    if not matching(selected, "语音回复使用 · 未配置", exact=True):
        raise SystemExit("Gemini text selection changed the DeepSeek voice setting.")
    tap_label(selected, "切换文字模型为 DeepSeek")
    pane = wait_for("当前文字模型：DeepSeek", exact=True)
    tap_label(pane, "切换文字模型为 Gemini")
    pane = wait_for("当前文字模型：Gemini", exact=True)
    tap_label(pane, "Gemini")
    dialog = wait_for("配置 Gemini", exact=True)
    if matching(dialog, "gemini-ci-synthetic") or matching(dialog, "FixtureKeyNotValidForAnyService"):
        raise SystemExit("A saved Gemini fixture was unexpectedly echoed in the credential editor.")
    tap_label(dialog, "移除本机凭据")
    tap_label(wait_for("移除 Gemini 凭据？", exact=True), "移除")
    cleared = wait_for("仅文字 · 未配置", exact=True)
    if not matching(cleared, "当前文字模型：DeepSeek", exact=True):
        raise SystemExit("Removing the selected Gemini fixture did not recover the default text provider.")
    shell("input", "keyevent", "4")
    print("Verified airplane-mode Gemini fixture save, explicit text switch, unchanged voice, and removal.")
    return wait_for("AI 模型与 API")


def check_empty_local_skills(import_fixture=False):
    profile = reveal_home_label("本地技能")
    tap_label(profile, "本地技能")
    pane = wait_for("暂无已导入技能", exact=True)
    if not matching(pane, "选择 SKILL.md", exact=True):
        raise SystemExit("The app did not expose a local skill picker.")
    if matching(pane, "运行技能", exact=True):
        raise SystemExit("The offline catalog unexpectedly exposed execution.")
    if import_fixture:
        import_local_skill_through_documents_ui(pane)
        pane = wait_for("aqara-ci-test", exact=True)
        import_local_skill_through_documents_ui(pane, unversioned=True)
    shell("input", "keyevent", "4")
    print("Verified the skills directory and return.")
    return wait_for("AI 模型与 API")


def import_local_skill_through_documents_ui(pane, unversioned=False):
    if shell("getprop", "ro.kernel.qemu") != "1":
        raise SystemExit("The synthetic document must only be seeded on the isolated emulator.")
    # .txt requests text/plain reliably across the Android sample document providers.
    # The document itself uses the app's admitted SKILL.md metadata format.
    name = "aqara-ci-preview-fixture.txt" if unversioned else "aqara-ci-skill-fixture.txt"
    remote = "/sdcard/Download/" + name
    fixture = ("---\nname: aqara-ci-test\nversion: 1.0.0\n"
               "description: Synthetic offline fixture\n---\n"
               "This text is not executed or sent anywhere.\n")
    if unversioned:
        fixture = ('---\nname: ci-preview\n'
                   'description: "Multiline metadata\nwith no version."\n---\nInert preview.\n')
    try:
        with tempfile.TemporaryDirectory() as directory:
            local = Path(directory, name)
            local.write_text(fixture, encoding="utf-8")
            adb("push", str(local), remote)
        # The default Downloads root includes the file through the platform provider.
        shell("am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file://" + remote)
        tap_label(pane, "选择 SKILL.md")
        picker = wait_for("Show roots", exact=True, packages=PICKERS)
        if not matching(picker, name, exact=True, packages=PICKERS):
            tap_label(picker, "Show roots", packages=PICKERS)
            drawer = wait_for("Downloads", exact=True, packages=PICKERS)
            tap_label(drawer, "Downloads", packages=PICKERS)
            picker = wait_for(name, exact=True, packages=PICKERS)
        tap_label(picker, name, packages=PICKERS)
        if unversioned:
            imported = wait_for("ci-preview", exact=True)
            if not matching(imported, "未声明版本 · 不可执行", exact=True):
                raise SystemExit("Unversioned preview was not clearly marked non-executable.")
            print("Verified an unversioned multiline skill previews without runtime permission.")
            return
        imported = wait_for("aqara-ci-test", exact=True)
        if not matching(imported, "版本 1.0.0 · 不可执行", exact=True):
            raise SystemExit("An imported document did not produce an inert versioned listing.")
        if matching(imported, "This text is not executed or sent anywhere."):
            raise SystemExit("Raw skill body was exposed in the metadata-only listing.")
        print("Verified a real system document selection and inert metadata listing.")
        tap_label(imported, "检查本机技能目录")
        consent = wait_for("检查本机目录？", exact=True)
        if matching(consent, "本机只读检查完成：1 条", exact=True):
            raise SystemExit("The local capability was invoked without confirmation.")
        tap_label(consent, "取消")
        imported = wait_for("aqara-ci-test", exact=True)
        if matching(imported, "本机只读检查完成：1 条", exact=True):
            raise SystemExit("Cancelling permission still dispatched the read.")
        tap_label(imported, "检查本机技能目录")
        tap_label(wait_for("检查本机目录？", exact=True), "确认检查")
        wait_for("本机只读检查完成：1 条", exact=True)
        print("Verified a confirmed read-only capability and no dispatch on cancellation.")
    finally:
        shell("rm", "-f", remote)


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
    parser.add_argument("--check-scenes", action="store_true")
    parser.add_argument("--check-settings", action="store_true")
    parser.add_argument("--check-gemini-fixture", action="store_true")
    parser.add_argument("--check-skills", action="store_true")
    parser.add_argument("--import-skill-fixture", action="store_true")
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
    if options.check_gemini_fixture:
        if not options.check_settings:
            parser.error("--check-gemini-fixture requires --check-settings")
        shell("cmd", "connectivity", "airplane-mode", "enable")
    shell("svc", "wifi", "disable")
    shell("svc", "data", "disable")
    try:
        wait_for("未连接家庭", exact=True)
        png = capture_png((390, 860))
        Path(os.environ["RUNNER_TEMP"], "aqara-v3-home-390x860.png").write_bytes(png)
        if options.check_scenes:
            home = reveal_home_label("生活场景")
            tap_label(home, "生活场景")
            scene = wait_for("暂无已核验的场景数据", exact=True)
            if any(matching(scene, title, exact=True) for title in ("回家模式", "睡眠模式", "夜间关灯", "离家提醒")):
                raise SystemExit("The unconnected scene screen shows fake example rows.")
            require_disabled(scene, "检查场景返回格式（只读）")
            tap_label(scene, "检查场景返回格式（只读）")
            scene = wait_for("暂无已核验的场景数据", exact=True)
            if matching(scene, "正在检查返回格式") or matching(scene, "格式检查 · 不是场景列表"):
                raise SystemExit("Scene shape check started without a verified connection.")
            print("Verified scene shape checking is disabled without a configured household.")
            Path(os.environ["RUNNER_TEMP"], "aqara-v3-scenes-390x860.png").write_bytes(capture_png((390, 860)))
            shell("input", "keyevent", "4")
            wait_for("未连接家庭", exact=True)
        home = reveal_home_label()
        tap_label(home, "我的")
        settings = wait_for("AI 模型与 API")
        if options.check_settings:
            settings = check_empty_credential_editor(settings)
            settings = check_empty_execution_history(settings)
            settings = check_empty_gemini_editor(settings)
        if options.check_gemini_fixture:
            settings = check_gemini_fixture_selection(settings)
        if options.check_skills:
            settings = check_empty_local_skills(import_fixture=options.import_skill_fixture)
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
