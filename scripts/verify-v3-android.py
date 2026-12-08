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


def visible_label_summary(root, packages=(PACKAGE,), limit=24):
    if root is None:
        return ""
    labels = []
    for node in root.iter("node"):
        if packages and node.get("package") not in packages:
            continue
        for value in (node.get("text", "").strip(), node.get("content-desc", "").strip()):
            if value and value not in labels:
                labels.append(value)
            if len(labels) >= limit:
                break
        if len(labels) >= limit:
            break
    if not labels:
        return " Visible labels: <none>."
    return " Visible labels: " + " | ".join(labels)


def on_screen_center(node):
    edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not edges:
        return None
    left, top, right, bottom = map(int, edges.groups())
    if 0 <= left < right <= 390 and 0 <= top < bottom <= 860:
        return ((left + right) // 2, (top + bottom) // 2)
    return None


def swipe_content_up(root):
    """Drag upward inside the largest app scrollable so lower rows enter the 390x860 viewport."""
    scrolls = []
    for node in root.iter("node"):
        if node.get("package") != PACKAGE or node.get("scrollable") != "true":
            continue
        edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if not edges:
            continue
        left, top, right, bottom = map(int, edges.groups())
        if right - left > 180 and bottom - top > 200:
            scrolls.append((left, top, right, bottom))
    if not scrolls:
        return False
    left, top, right, bottom = max(scrolls, key=lambda box: (box[3] - box[1]) * (box[2] - box[0]))
    x = (left + right) // 2
    span = bottom - top
    y_from = min(bottom - 24, bottom - span // 6)
    y_to = max(top + 24, top + span // 5)
    if y_from <= y_to:
        return False
    shell("input", "swipe", str(x), str(y_from), str(x), str(y_to), "450")
    return True


def wait_for(label, exact=False, packages=(PACKAGE,)):
    last_root = None
    for attempt in range(7):
        try:
            root = snapshot()
            last_root = root
            if matching(root, label, exact=exact, packages=packages):
                return root
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        if attempt < 6:
            time.sleep(2)
    raise SystemExit(
        f"Expected screen label not found: {label}.{visible_label_summary(last_root, packages)}"
    )


def tap_label(root, label, packages=(PACKAGE,), exact=True):
    centers = set()
    for node in matching(root, label, exact=exact, packages=packages):
        center = on_screen_center(node)
        if center:
            centers.add(center)
    if len(centers) != 1:
        raise SystemExit(
            f"No unique visible control: {label}.{visible_label_summary(root, packages)}"
        )
    x, y = centers.pop()
    shell("input", "tap", str(x), str(y))


def tap_present_label(root, labels):
    for label in labels:
        if matching(root, label):
            tap_label(root, label, exact=False)
            return
    raise SystemExit(
        f"No visible home entry to tap: {', '.join(labels)}.{visible_label_summary(root)}"
    )


def ensure_on_screen(label, exact=True):
    last_root = None
    for _ in range(8):
        try:
            root = snapshot()
            last_root = root
            centers = [on_screen_center(node) for node in matching(root, label, exact=exact)]
            centers = [center for center in centers if center]
            if len(set(centers)) == 1:
                return root
            if not swipe_content_up(root):
                time.sleep(0.4)
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        time.sleep(0.6)
    raise SystemExit(
        f"Control not on screen after scrolling: {label}.{visible_label_summary(last_root)}"
    )


def reveal_home_label(*labels):
    # Reacquire the accessibility tree after the viewport and after each scroll.
    # The home hub entry is pinned in the bottom chrome; settings rows may need a scroll.
    if not labels:
        labels = ("我的",)
    last_root = None
    for _ in range(8):
        try:
            root = snapshot()
            last_root = root
            if any(matching(root, label) for label in labels):
                return root
            if not swipe_content_up(root):
                time.sleep(0.4)
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        time.sleep(0.8)
    joined = ", ".join(labels)
    raise SystemExit(
        f"Expected home entry not visible after scrolling: {joined}.{visible_label_summary(last_root)}"
    )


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
    pane = wait_for("5. 家庭 MCP")
    wait_for("未配置", exact=True)
    # The Aqara row lives inside a collapsed section under the custom-MCP block.
    if not any(on_screen_center(node) for node in matching(pane, "Aqara MCP", exact=True)):
        pane = ensure_on_screen("5. 家庭 MCP")
        tap_label(pane, "5. 家庭 MCP")
        pane = wait_for("Aqara MCP", exact=True)
    if not any(on_screen_center(node) for node in matching(pane, "Aqara MCP", exact=True)):
        pane = ensure_on_screen("Aqara MCP")
    tap_label(pane, "Aqara MCP")
    dialog = wait_for("配置 Aqara MCP", exact=True)
    if not matching(dialog, "MCP 凭据", exact=True):
        raise SystemExit("The Aqara editor does not show its single credential field.")
    require_disabled(dialog, "保存到本机")
    if PACKAGE == "com.aqaraassistant.app.v3preview":
        if shell("settings", "get", "global", "airplane_mode_on") != "1":
            raise SystemExit("The synthetic Aqara credential requires airplane mode.")
        shell("settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        tap_label(dialog, "MCP 凭据")
        shell("input", "text", "https://agent.aqara.com/open/mcp%sBearer%sFixtureNotAKey")
        ready = wait_for("已识别服务地址和密钥", exact=True)
        tap_label(ready, "保存到本机")
        saved = wait_for("凭据已保存，可以测试连接。", exact=True)
        tap_label(saved, "测试连接")
        failed = wait_for("凭据已保留，可以重试")
        if not matching(failed, "已保存到本机 · 未验证", exact=True):
            raise SystemExit("The Aqara fixture disappeared after a failed connection test.")
        tap_label(failed, "测试连接")
        failed = wait_for("凭据已保留，可以重试")
        tap_label(failed, "Aqara MCP")
        dialog = wait_for("配置 Aqara MCP", exact=True)
        tap_label(dialog, "移除本机凭据")
        confirmation = wait_for("移除 Aqara MCP 凭据？", exact=True)
        tap_label(confirmation, "移除")
    else:
        tap_label(dialog, "取消")
    pane = wait_for("未配置", exact=True)
    if matching(pane, "配置 Aqara MCP", exact=True):
        raise SystemExit("The credential editor stayed open after closing.")
    shell("input", "keyevent", "4")
    profile = wait_for("AI 模型与 API")
    print("Verified the single Aqara credential editor in its clean state.")
    return profile


def check_empty_execution_history(profile):
    tap_label(profile, "执行记录")
    history = wait_for("8. 执行记录")
    if not matching(history, "暂无执行记录", exact=True):
        history = ensure_on_screen("8. 执行记录")
        tap_label(history, "8. 执行记录")
        history = wait_for("暂无执行记录", exact=True)
    if any(
        matching(history, text)
        for text in ("确认成功", "结果未核实", "等待确认", "模型请求", "示例")
    ):
        raise SystemExit("Unconfigured execution history shows an unearned result or example.")
    shell("input", "keyevent", "4")
    print("Verified session-only history starts empty and returns to profile.")
    return wait_for("AI 模型与 API")


def check_empty_custom_model_editor(profile):
    tap_label(profile, "AI 模型与 API")
    pane = wait_for("1. 自定义模型接入")
    if not matching(pane, "添加模型配置", exact=True):
        pane = ensure_on_screen("1. 自定义模型接入")
        tap_label(pane, "1. 自定义模型接入")
        pane = wait_for("添加模型配置")
    add = pane if any(on_screen_center(node) for node in matching(pane, "添加模型配置", exact=True)) else ensure_on_screen("添加模型配置")
    tap_label(add, "添加模型配置")
    dialog = wait_for("添加模型配置", exact=True)
    if not matching(dialog, "API Key"):
        raise SystemExit("Custom model editor does not expose API Key field.")
    require_disabled(dialog, "保存到本机")
    tap_label(dialog, "取消")
    shell("input", "keyevent", "4")
    print("Verified an empty custom model editor cannot save without credentials.")
    return wait_for("AI 模型与 API")


def check_custom_model_fixture(profile):
    # Only synthetic data, only in a disposable emulator. Never submit an AI prompt.
    if shell("settings", "get", "global", "airplane_mode_on") != "1":
        raise SystemExit("The custom model fixture requires airplane mode.")
    shell("settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
    tap_label(profile, "AI 模型与 API")
    pane = wait_for("1. 自定义模型接入")
    tap_label(pane, "1. 自定义模型接入")
    tap_label(wait_for("添加模型配置"), "添加模型配置")
    dialog = wait_for("添加模型配置", exact=True)
    tap_label(dialog, "配置名称")
    shell("input", "text", "ci-synthetic")
    tap_label(wait_for("添加模型配置", exact=True), "API Key")
    shell("input", "text", "FixtureKeyNotValidForAnyService")
    dialog = wait_for("添加模型配置", exact=True)
    active = [node for node in matching(dialog, "保存到本机", exact=True)
              if node.get("enabled") == "true"]
    if not active:
        raise SystemExit("Synthetic custom model input did not enable Save.")
    ime = shell("dumpsys", "input_method")
    if re.search(r"\bmInputShown=true\b", ime):
        shell("input", "keyevent", "4")
        dialog = wait_for("添加模型配置", exact=True)
    tap_label(dialog, "保存到本机")
    for _ in range(7):
        saved = snapshot()
        if matching(saved, "已保存到本机 · 未验证") or matching(saved, "ci-synthetic"):
            break
        if matching(saved, "凭据暂不可用"):
            raise SystemExit("Custom model fixture local encrypted write was unavailable.")
        time.sleep(2)
    else:
        raise SystemExit("Custom model fixture did not save.")
    tap_label(saved, "移除本机凭据")
    tap_label(wait_for("移除", exact=True), "移除")
    shell("input", "keyevent", "4")
    print("Verified airplane-mode custom model fixture save and removal.")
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


def scroll_to_label(label):
    for _ in range(6):
        root = snapshot()
        if matching(root, label):
            return root
        shell("input", "swipe", "195", "620", "195", "280", "280")
        time.sleep(0.8)
    return wait_for(label)


def scroll_settings_to_top():
    for _ in range(5):
        shell("input", "swipe", "195", "320", "195", "680", "300")
        time.sleep(0.35)


def tap_point(x, y):
    shell("input", "tap", str(x), str(y))


HOME_MCP_TAB_BODY = (
    "添加 MCP 服务",
    "自定义 MCP 服务",
    "5. 家庭 MCP",
    "远程 Streamable HTTP",
)


def on_home_mcp_settings_tab(root):
    return any(matching(root, label) for label in HOME_MCP_TAB_BODY)


def try_tap_label(root, label, *, exact=True):
    candidates = []
    for node in matching(root, label, exact=exact):
        edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if not edges:
            continue
        left, top, right, bottom = map(int, edges.groups())
        if 0 <= left < right <= 390 and 0 <= top < bottom <= 860:
            area = (right - left) * (bottom - top)
            candidates.append((area, (left + right) // 2, (top + bottom) // 2))
    if not candidates:
        return False
    _, x, y = max(candidates, key=lambda item: item[0])
    tap_point(x, y)
    return True


def try_tap_resource_id(root, fragment):
    candidates = []
    for node in root.iter("node"):
        if node.get("package") != PACKAGE:
            continue
        if fragment not in node.get("resource-id", ""):
            continue
        edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if not edges:
            continue
        left, top, right, bottom = map(int, edges.groups())
        if 0 <= left < right <= 390 and 0 <= top < bottom <= 860:
            area = (right - left) * (bottom - top)
            candidates.append((area, (left + right) // 2, (top + bottom) // 2))
    if not candidates:
        return False
    _, x, y = max(candidates, key=lambda item: item[0])
    tap_point(x, y)
    return True


def tap_settings_home_mcp_tab():
    """Home MCP tab content is composed only when selectedTab == HomeMcp."""
    scroll_settings_to_top()
    for _ in range(8):
        root = snapshot()
        if on_home_mcp_settings_tab(root):
            return root
        tapped = (
            try_tap_resource_id(root, "settings_tab_HomeMcp")
            or try_tap_label(root, "家庭连接 · MCP", exact=True)
            or try_tap_label(root, "家庭 MCP", exact=True)
        )
        if not tapped:
            tap_point(195, 268)
        time.sleep(1.0)
    raise SystemExit("Could not select Home MCP settings tab.")


def open_custom_mcp_section():
    """Custom MCP lives on the 家庭 MCP settings tab (collapsible section, collapsed by default)."""
    wait_for("AI 模型与 API")
    tap_settings_home_mcp_tab()
    for attempt in range(16):
        root = snapshot()
        if matching(root, "添加 MCP 服务", exact=True):
            return root
        if matching(root, "自定义 MCP 服务"):
            tap_label(root, "自定义 MCP 服务", exact=False)
            time.sleep(0.7)
            continue
        if matching(root, "远程 Streamable HTTP"):
            tap_label(root, "远程 Streamable HTTP", exact=False)
            time.sleep(0.7)
            continue
        shell("input", "swipe", "195", "650", "195", "260", "350")
        time.sleep(0.7)
    raise SystemExit("Could not open custom MCP settings section.")


def check_custom_mcp_single_card():
    pane = open_custom_mcp_section()
    tap_label(pane, "添加 MCP 服务")
    dialog = wait_for("添加 MCP 服务", exact=True)
    # Focus name field via first EditText in dialog
    edits = [n for n in dialog.iter("node") if n.get("package") == PACKAGE and n.get("class", "").endswith("EditText")]
    if len(edits) < 2:
        raise SystemExit("Custom MCP editor did not expose name/url fields.")
    for node, value in zip(edits[:2], ("CI 测试 MCP", "https://example.com/mcp")):
        bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if not bounds:
            raise SystemExit("Could not locate MCP field bounds.")
        x = (int(bounds[1]) + int(bounds[3])) // 2
        y = (int(bounds[2]) + int(bounds[4])) // 2
        shell("input", "tap", str(x), str(y))
        shell("input", "text", value.replace(" ", "%s"))
    tap_label(wait_for("保存到本机", exact=True), "保存到本机")
    for _ in range(8):
        saved = snapshot()
        if matching(saved, "CI 测试 MCP", exact=True):
            break
        time.sleep(1.5)
    else:
        raise SystemExit("Custom MCP save did not show a server card.")
    if matching(saved, "保存到本机", exact=True):
        shell("input", "keyevent", "4")
        saved = wait_for("CI 测试 MCP", exact=True)
    cards = matching(saved, "CI 测试 MCP", exact=True)
    if len(cards) != 1:
        raise SystemExit(f"Expected exactly one MCP card, found {len(cards)}.")
    Path(os.environ["RUNNER_TEMP"], "aqara-v107-custom-mcp-settings.png").write_bytes(capture_png((390, 860)))
    print("Verified custom MCP editor save renders a single server card.")


def navigate_to_profile():
    home = wait_for("未连接家庭", exact=True)
    tap_label(home, "我的", exact=True)
    return wait_for("AI 模型与 API")


def navigate_to_home():
    root = snapshot()
    if matching(root, "未连接家庭", exact=True):
        return root
    tap_label(root, "家", exact=True)
    return wait_for("未连接家庭", exact=True)


def check_voice_call_screen():
    shell("pm", "grant", PACKAGE, "android.permission.RECORD_AUDIO")
    navigate_to_home()
    home = wait_for("开始语音", exact=True)
    tap_label(home, "开始语音")
    time.sleep(1)
    root = snapshot()
    if matching(root, "语音通话", exact=True):
        Path(os.environ["RUNNER_TEMP"], "aqara-v107-voice-call-screen.png").write_bytes(capture_png((390, 860)))
        print("Captured voice call surface screenshot.")
        return
    if matching(root, "请先在「我的」配置") or matching(root, "配置工作模型"):
        print("Home phone control stays on the credential gate without a configured voice stack.")
        return
    raise SystemExit(
        "Home phone control did not open voice call or show the credential gate."
        + visible_label_summary(root)
    )


def check_hold_to_talk_listening():
    shell("pm", "grant", PACKAGE, "android.permission.RECORD_AUDIO")
    navigate_to_home()
    shell("input", "swipe", "195", "775", "195", "775", "1500")
    time.sleep(2)
    during = snapshot()
    shell("input", "tap", "195", "600")
    if not (
        matching(during, "正在听")
        or matching(during, "正在聆听")
        or matching(during, "配置模型")
        or matching(during, "配置豆包")
        or matching(during, "请先在「我的」配置工作模型与语音识别")
        or matching(during, "配置 API Key")
    ):
        raise SystemExit(
            "Long press on the home voice bar did not enter hold-to-talk UI."
            + visible_label_summary(during)
        )
    print("Verified press-and-hold on the home voice bar enters listening or credential hint.")


def run_v107_emulator_smoke():
    """Minimal emulator gate for v1.0.7: MCP card, voice call UI, hold-to-talk. Skips legacy home-hub scroll checks."""
    wait_for("未连接家庭", exact=True)
    navigate_to_profile()
    check_custom_mcp_single_card()
    check_voice_call_screen()
    check_hold_to_talk_listening()
    pid = shell("pidof", PACKAGE)
    if not pid.isdigit() or b"FATAL EXCEPTION" in adb("logcat", "--pid=" + pid, "-d", "-v", "brief"):
        raise SystemExit("The app crashed during v1.0.7 emulator smoke.")
    print("Verified v1.0.7 emulator smoke (MCP, voice call, hold-to-talk).")


UNCONFIGURED_ASSISTANT = "请先在「我的」配置 API Key"


def verify_unconfigured_voice():
    inactive = wait_for("开始语音", exact=True)
    # A disabled control still has bounds. Attempt an actual tap without granting permission or keys.
    tap_label(inactive, "开始语音")
    time.sleep(1)
    held = wait_for(UNCONFIGURED_ASSISTANT)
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
    parser.add_argument("--check-custom-mcp-ui", action="store_true")
    parser.add_argument("--check-voice-call-screen", action="store_true")
    parser.add_argument(
        "--v107-emulator-smoke",
        action="store_true",
        help="v1.0.7 minimal emulator: MCP UI, voice call screen, hold-to-talk (skips home-hub scene scroll).",
    )
    options = parser.parse_args()
    if shell("getprop", "ro.kernel.qemu") != "1":
        raise SystemExit("This check must run on the isolated Android emulator.")
    if options.v107_emulator_smoke:
        run_v107_emulator_smoke()
        return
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
            hub_labels = ("记忆偏好/场景/自动化", "记忆偏好场景自动化")
            home = reveal_home_label(*hub_labels)
            tap_present_label(home, hub_labels)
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
        home = reveal_home_label("我的")
        tap_label(home, "我的")
        settings = wait_for("AI 模型与 API")
        if options.check_settings:
            settings = check_empty_credential_editor(settings)
            settings = check_empty_execution_history(settings)
            settings = check_empty_custom_model_editor(settings)
        if options.check_gemini_fixture:
            settings = check_custom_model_fixture(settings)
        if options.check_skills:
            settings = check_empty_local_skills(import_fixture=options.import_skill_fixture)
        if options.check_custom_mcp_ui:
            if not options.check_settings:
                parser.error("--check-custom-mcp-ui requires --check-settings")
            check_custom_mcp_single_card()
            settings = wait_for("AI 模型与 API")
        tap_label(settings, "家")
        home = wait_for("未连接家庭", exact=True)
        tap_label(home, "AI")
        if options.assistant == "deepseek":
            ui = wait_for(UNCONFIGURED_ASSISTANT)
            if any(
                node.get("package") == PACKAGE
                and node.get("enabled") == "true"
                and node.get("class", "").endswith("EditText")
                for node in ui.iter("node")
            ):
                raise SystemExit("Assistant exposes an editable composer without a credential.")
            if options.check_voice_deny:
                verify_unconfigured_voice()
            if options.check_voice_call_screen:
                check_voice_call_screen()
            elif not options.check_voice_call_screen:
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
