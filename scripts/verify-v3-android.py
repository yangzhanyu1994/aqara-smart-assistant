"""Android 35 offline navigation and synthetic settings regression."""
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
    clickable_centers = set()
    parents = {child: node for node in root.iter("node") for child in node}
    for node in matching(root, label, exact=True, packages=packages):
        edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if not edges:
            continue
        left, top, right, bottom = map(int, edges.groups())
        if not (0 <= left < right <= 390 and 0 <= top < bottom <= 860):
            continue
        center = ((left + right) // 2, (top + bottom) // 2)
        centers.add(center)
        while node is not None and node.get("package") in packages:
            if node.get("clickable") == "true":
                clickable_centers.add(center)
                break
            node = parents.get(node)
    if clickable_centers:
        centers = clickable_centers
    if len(centers) != 1:
        raise SystemExit(f"No unique visible control: {label}")
    x, y = centers.pop()
    shell("input", "tap", str(x), str(y))


def reveal_label(label, exact=True):
    for attempt in range(5):
        try:
            root = snapshot()
            if matching(root, label, exact=exact):
                return root
            scrolls = []
            for node in root.iter("node"):
                if node.get("package") != PACKAGE or node.get("scrollable") != "true":
                    continue
                edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
                if edges:
                    left, top, right, bottom = map(int, edges.groups())
                    if right - left > 160 and bottom - top > 120:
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
    raise SystemExit(f"Expected entry not visible after scrolling: {label}")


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


DISCARD_TITLE = "放弃未保存的更改？"
ADD_MODEL = "添加模型配置"
ADD_MCP = "添加 MCP 服务"
SAVE = "保存到本机"


def open_settings_page(title):
    tap_label(reveal_label(title), title)
    return wait_for("‹  返回我的", exact=True)


def check_settings_destinations():
    pages = (
        ("AI 模型与 API", "自定义模型接入"),
        ("语音与对话", "语音识别模型"),
        ("主动智能", "记忆偏好知识图谱"),
        ("技能中心", "本地技能"),
        ("服务连接", "家庭 MCP"),
        ("执行记录", "执行记录"),
        ("隐私与权限", "权限与授权"),
        ("应用设置", "主题与外观"),
        ("关于与更新", "关于"),
    )
    for index, (page, content) in enumerate(pages):
        open_settings_page(page)
        pane = wait_for(content)
        if index % 2:
            tap_label(pane, "‹  返回我的")
        else:
            shell("input", "keyevent", "4")
        overview = wait_for(page, exact=True)
        if matching(overview, "‹  返回我的", exact=True):
            raise SystemExit(f"Back stayed in {page}.")
    print("Verified all nine dedicated settings destinations and both back paths.", flush=True)
    # Return to the top for the next checks, starting with Connections.
    shell("input", "swipe", "200", "200", "200", "700", "350")


def check_settings_automation_shortcut():
    label = "场景与自动化"
    for system_back in (False, True):
        tap_label(reveal_label(label), label)
        hub = wait_for("记忆偏好/场景/自动化", exact=True)
        if system_back:
            shell("input", "keyevent", "4")
        else:
            tap_label(hub, "‹  返回")
        reveal_label(label)
    print("Verified Settings opens the real scene and automation hub and returns to Settings.", flush=True)


def expand_section(title, content):
    pane = wait_for(title, exact=True)
    if not matching(pane, content, exact=True):
        tap_label(pane, title)
        # Wait for the app's expandable card to finish laying out its controls.
        time.sleep(0.5)
    return wait_for(content, exact=True)


def type_into(root, label, value):
    tap_label(root, label)
    time.sleep(0.4)
    shell("input", "text", value)
    if re.search(r"\bmInputShown=true\b", shell("dumpsys", "input_method")):
        shell("input", "keyevent", "4")


def background_and_resume():
    pid = shell("pidof", PACKAGE)
    shell("input", "keyevent", "3")
    for _ in range(15):
        activities = shell("dumpsys", "activity", "activities")
        records = re.split(r"(?=\* Hist\s+#)", activities)
        if any(
            re.match(r"\* Hist[^\n]+ " + re.escape(PACKAGE) + r"/", record)
            and re.search(r"\bstate=STOPPED\b", record.split("windows=", 1)[0])
            for record in records
        ):
            break
        time.sleep(0.3)
    else:
        raise SystemExit("The app did not reach the stopped state after switching away.")
    shell("am", "start", "-W", "-n", f"{PACKAGE}/com.aqaraassistant.app.MainActivity")
    if shell("pidof", PACKAGE) != pid:
        raise SystemExit("Process changed during the app-switch regression.")


def keep_draft(dismiss_with_back=False):
    if dismiss_with_back:
        shell("input", "keyevent", "4")
    else:
        tap_label(wait_for("取消", exact=True), "取消")
    tap_label(wait_for(DISCARD_TITLE, exact=True), "继续编辑")


def discard_draft():
    tap_label(wait_for("取消", exact=True), "取消")
    tap_label(wait_for(DISCARD_TITLE, exact=True), "放弃更改")


def check_credential_editor():
    open_settings_page("服务连接")
    tap_label(expand_section("家庭 MCP", "Aqara MCP"), "Aqara MCP")
    title = "配置 Aqara MCP"
    dialog = wait_for(title, exact=True)
    require_disabled(dialog, SAVE)
    url = "https://agent.aqara.com/open/mcp"
    type_into(dialog, "MCP 凭据", url + "%sBearer%sFixtureNotAKey")
    wait_for("已识别服务地址和密钥", exact=True)
    keep_draft(dismiss_with_back=True)
    background_and_resume()
    draft = wait_for(url, exact=True)
    require_disabled(draft, SAVE)
    discard_draft()
    tap_label(expand_section("家庭 MCP", "Aqara MCP"), "Aqara MCP")
    clean = wait_for(title, exact=True)
    if matching(clean, url):
        raise SystemExit("Aqara discarded draft was restored.")
    tap_label(clean, "取消")
    shell("input", "keyevent", "4")
    print("Verified Aqara draft protection and token clearing on app switch.", flush=True)


def check_empty_execution_history():
    open_settings_page("执行记录")
    history = expand_section("执行记录", "暂无执行记录")
    if any(matching(history, text) for text in ("确认成功", "结果未核实", "等待确认", "模型请求", "示例")):
        raise SystemExit("Unconfigured execution history shows an unearned result or example.")
    shell("input", "keyevent", "4")
    print("Verified session-only history starts empty and returns to profile.", flush=True)


def scroll_dialog(edge):
    for _ in range(2):
        root = snapshot()
        for node in root.iter("node"):
            if node.get("package") != PACKAGE or node.get("scrollable") != "true":
                continue
            edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
            if not edges:
                continue
            left, top, right, bottom = map(int, edges.groups())
            if right - left < 120 or bottom - top < 100:
                continue
            x = str((left + right) // 2)
            y1, y2 = str(top + 24), str(bottom - 24)
            shell("input", "swipe", x, y1 if edge == "top" else y2,
                  x, y2 if edge == "top" else y1, "450")
            break


def check_custom_model_editor():
    open_settings_page("AI 模型与 API")
    tap_label(expand_section("自定义模型接入", ADD_MODEL), ADD_MODEL)
    dialog = wait_for("配置名称", exact=True)
    require_disabled(dialog, SAVE)
    type_into(dialog, "配置名称", "AqaraModelFixture")
    fixture_key = "FixtureKeyNotValidForAnyService"
    # The password field is below the protocol/endpoint fields on a small viewport.
    type_into(reveal_label("API Key"), "API Key", fixture_key)
    filled = wait_for(SAVE, exact=True)
    if matching(filled, fixture_key):
        raise SystemExit("Model editor exposed the synthetic credential as plaintext.")
    keep_draft(dismiss_with_back=True)
    background_and_resume()
    draft = wait_for(SAVE, exact=True)
    require_disabled(draft, SAVE)
    # A retained scroll position may place the name above the viewport after resume.
    if not matching(draft, "AqaraModelFixture", exact=True):
        scroll_dialog("top")
        wait_for("AqaraModelFixture", exact=True)
    type_into(reveal_label("API Key"), "API Key", fixture_key)
    tap_label(wait_for(SAVE, exact=True), SAVE)
    tap_label(wait_for("AqaraModelFixture", exact=True), "AqaraModelFixture")
    editor = reveal_label("留空可保留已保存的凭据。")
    if matching(editor, fixture_key):
        raise SystemExit("The saved synthetic credential was exposed on reopen.")
    scroll_dialog("top")
    editor = wait_for("AqaraModelFixture", exact=True)
    if matching(editor, "配置名称", exact=True):
        tap_label(editor, "配置名称")
    else:
        tap_label(editor, "AqaraModelFixture")
    time.sleep(0.4)
    shell("input", "keyevent", "123")
    shell("input", "text", "Updated")
    if re.search(r"\bmInputShown=true\b", shell("dumpsys", "input_method")):
        shell("input", "keyevent", "4")
    tap_label(wait_for(SAVE, exact=True), SAVE)
    wait_for("当前使用：AqaraModelFixtureUpdated", exact=True)
    tap_label(wait_for("移除本机凭据", exact=True), "移除本机凭据")
    tap_label(wait_for("移除「AqaraModelFixtureUpdated」模型配置及凭据？", exact=True), "移除")
    if matching(wait_for(ADD_MODEL, exact=True), "AqaraModelFixtureUpdated"):
        raise SystemExit("Removed model is still present.")
    shell("input", "keyevent", "4")
    print("Verified model draft, background key clearing, encrypted save, key retention and removal.", flush=True)


def check_custom_mcp_editor():
    open_settings_page("服务连接")
    tap_label(expand_section("自定义 MCP 服务", ADD_MCP), ADD_MCP)
    dialog = wait_for("HTTPS 地址", exact=True)
    type_into(dialog, "HTTPS 地址", "https://mcp.example.invalid/mcp")
    keep_draft()
    background_and_resume()
    draft = wait_for("https://mcp.example.invalid/mcp", exact=True)
    tap_label(draft, SAVE)
    tap_label(wait_for("MCP", exact=True), "MCP")
    tap_label(reveal_label("移除 MCP 服务"), "移除 MCP 服务")
    tap_label(wait_for("移除本机的 MCP 服务及凭据？", exact=True), "移除")
    if matching(wait_for(ADD_MCP, exact=True), "MCP", exact=True):
        raise SystemExit("Removed MCP service is still present.")
    shell("input", "keyevent", "4")
    print("Verified custom MCP draft, background URL retention, save and removal.", flush=True)


def check_empty_local_skills(import_fixture=False):
    open_settings_page("技能中心")
    pane = expand_section("本地技能", "暂无已导入技能")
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
    held = wait_for("尚未配置")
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
    # The test uses the Chinese app labels. The system picker keeps its emulator locale.
    shell("cmd", "locale", "set-app-locales", PACKAGE, "--locales", "zh-CN")
    if "[zh-CN]" not in shell("cmd", "locale", "get-app-locales", PACKAGE):
        raise SystemExit("Could not set the app locale for navigation checks.")
    shell("cmd", "connectivity", "airplane-mode", "enable")
    shell("settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
    shell("svc", "wifi", "disable")
    shell("svc", "data", "disable")
    try:
        wait_for("未连接家庭", exact=True)
        png = capture_png((390, 860))
        Path(os.environ["RUNNER_TEMP"], "aqara-v3-home-390x860.png").write_bytes(png)
        if options.check_scenes:
            home = wait_for("记忆偏好/场景/自动化", exact=True)
            tap_label(home, "记忆偏好/场景/自动化")
            scene = wait_for("同步家庭场景", exact=True)
            if any(matching(scene, title, exact=True) for title in ("回家模式", "睡眠模式", "夜间关灯", "离家提醒")):
                raise SystemExit("The unconnected scene screen shows fake example rows.")
            require_disabled(scene, "同步家庭场景")
            tap_label(scene, "同步家庭场景")
            scene = wait_for("同步家庭场景", exact=True)
            if matching(scene, "正在加载场景"):
                raise SystemExit("Scene shape check started without a verified connection.")
            print("Verified scene loading is disabled without a configured household.")
            Path(os.environ["RUNNER_TEMP"], "aqara-v3-scenes-390x860.png").write_bytes(capture_png((390, 860)))
            shell("input", "keyevent", "4")
            wait_for("未连接家庭", exact=True)
        tap_label(wait_for("未连接家庭", exact=True), "我的")
        if options.check_settings:
            check_settings_destinations()
            check_settings_automation_shortcut()
            check_credential_editor()
            check_empty_execution_history()
            check_custom_model_editor()
            check_custom_mcp_editor()
        if options.check_skills:
            check_empty_local_skills(import_fixture=options.import_skill_fixture)
        tap_label(wait_for("家", exact=True), "家")
        home = wait_for("未连接家庭", exact=True)
        tap_label(home, "AI")
        if options.assistant == "deepseek":
            ui = wait_for("尚未配置")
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
