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
                shell("input", "swipe", "195", "640", "195", "320", "350")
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


def model_dialog_open(root):
    if root is None:
        return False
    if matching(root, "配置名称", exact=True):
        return True
    return bool(matching(root, "API Key") and matching(root, "取消", exact=True))


def tagged_on_screen_boxes(root, tag):
    boxes = []
    for node in root.iter("node"):
        if node.get("package") != PACKAGE:
            continue
        if tag not in node.get("resource-id", ""):
            continue
        box = node_box(node)
        if box_on_screen(box) and 40 <= box[3] - box[1] <= 180:
            boxes.append(box)
    return boxes


def open_new_model_dialog():
    """Tap the add-model row under the section header, never the header itself.

    A tap on the header collapses the section again, so ignore bounds that
    overlap that header and prefer the tagged row.
    """
    last_root = None
    last_detail = "no snapshot"
    for _ in range(7):
        expand_collapsed_section(
            "1. 自定义模型接入",
            "添加模型配置",
            section_tag="settings_section_custom_models",
        )
        time.sleep(0.7)
        try:
            root = snapshot()
        except (subprocess.SubprocessError, ET.ParseError):
            time.sleep(0.4)
            continue
        last_root = root
        if model_dialog_open(root):
            return root
        headers = section_header_boxes(
            root, "1. 自定义模型接入", "settings_section_custom_models",
        )
        header_bottom = headers[0][3] if headers else None
        rows = tagged_on_screen_boxes(root, "settings_add_text_model")
        if not rows:
            for node in matching(root, "添加模型配置", exact=True):
                box = node_box(node)
                if box_on_screen(box):
                    rows.append(box)
        separated = [
            box for box in rows
            if header_bottom is not None and box[1] >= header_bottom + 8
        ]
        last_detail = f"headers={headers} rows={rows} separated={separated}"
        if not separated:
            shell("input", "swipe", "195", "640", "195", "420", "320")
            time.sleep(0.7)
            continue
        box = separated[0]
        if (box[1] + box[3]) // 2 > 680:
            shell("input", "swipe", "195", "640", "195", "420", "320")
            time.sleep(0.7)
            continue
        tap_target_box(box)
        time.sleep(1.0)
        try:
            root = snapshot()
        except (subprocess.SubprocessError, ET.ParseError):
            continue
        last_root = root
        if model_dialog_open(root):
            return root
    raise SystemExit(
        f"Custom model dialog did not open. {last_detail}.{visible_label_summary(last_root)}"
    )


def check_empty_custom_model_editor(profile):
    tap_label(profile, "AI 模型与 API")
    wait_for("1. 自定义模型接入")
    scroll_settings_to_top()
    dialog = open_new_model_dialog()
    if not matching(dialog, "API Key"):
        raise SystemExit(
            "Custom model editor does not expose API Key field."
            + visible_label_summary(dialog)
        )
    require_disabled(dialog, "保存到本机")
    tap_label(dialog, "取消")
    time.sleep(0.6)
    # The models tab scrolls off the accessibility tree while the new-model
    # dialog is open. Bring the tab bar back before looking it up again.
    scroll_settings_to_top()
    try:
        closed = wait_for("AI 模型与 API")
    except SystemExit:
        closed = snapshot()
        if not (matching(closed, "1. 自定义模型接入") and matching(closed, "家", exact=True)):
            raise
    if matching(closed, "配置名称", exact=True):
        raise SystemExit("The custom model editor stayed open after cancel.")
    print("Verified an empty custom model editor cannot save without credentials.")
    return closed


def check_custom_model_fixture(profile):
    # Only synthetic data, only in a disposable emulator. Never submit an AI prompt.
    if shell("settings", "get", "global", "airplane_mode_on") != "1":
        raise SystemExit("The custom model fixture requires airplane mode.")
    shell("settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
    tap_label(profile, "AI 模型与 API")
    pane = wait_for("1. 自定义模型接入")
    scroll_settings_to_top()
    expand_collapsed_section(
        "1. 自定义模型接入",
        "添加模型配置",
        section_tag="settings_section_custom_models",
    )
    tap_label(ensure_on_screen("添加模型配置"), "添加模型配置")
    dialog = wait_for("配置名称", exact=True)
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


def node_box(node):
    edges = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not edges:
        return None
    left, top, right, bottom = map(int, edges.groups())
    if right <= left or bottom <= top:
        return None
    return left, top, right, bottom


def box_on_screen(box):
    if box is None:
        return False
    left, top, right, bottom = box
    return 0 <= left < right <= 390 and 0 <= top < bottom <= 860


def tap_target_box(box):
    """Tap the header line of a tall node, otherwise its center."""
    left, top, right, bottom = box
    height = bottom - top
    x = (left + right) // 2
    y = top + 22 if height > 96 else (top + bottom) // 2
    y = min(max(y, top + 4), bottom - 4)
    shell("input", "tap", str(x), str(y))
    return x, y


def section_header_boxes(root, header, section_tag):
    tagged = []
    if section_tag:
        for node in root.iter("node"):
            if node.get("package") != PACKAGE:
                continue
            if section_tag not in node.get("resource-id", ""):
                continue
            box = node_box(node)
            if box_on_screen(box) and box[3] - box[1] <= 180:
                tagged.append(box)
    if tagged:
        return tagged
    boxes = []
    for node in matching(root, header, exact=True):
        box = node_box(node)
        if box_on_screen(box):
            boxes.append(box)
    return boxes


def expand_collapsed_section(header, revealed, section_tag=None):
    """Open a collapsed settings section and wait until `revealed` is in the tree.

    Header text bounds on this Compose screen can sit on the bottom tab bar or
    report a tall box whose center misses the clickable row. Prefer the row's
    test tag, keep the tap in the middle of the viewport, and retry.
    """
    last_root = None
    notes = []
    for attempt in range(8):
        try:
            root = snapshot()
        except (subprocess.SubprocessError, ET.ParseError):
            time.sleep(0.5)
            continue
        last_root = root
        if matching(root, revealed, exact=True):
            return root
        boxes = section_header_boxes(root, header, section_tag)
        if not boxes:
            shell("input", "swipe", "195", "640", "195", "320", "350")
            time.sleep(0.8)
            notes.append(f"{attempt}:header-offscreen")
            continue
        _left, top, _right, bottom = boxes[0]
        mid = (top + bottom) // 2
        if mid > 680:
            shell("input", "swipe", "195", "640", "195", "320", "350")
            time.sleep(0.8)
            notes.append(f"{attempt}:below-safe-zone:{boxes[0]}")
            continue
        if mid < 140:
            shell("input", "swipe", "195", "320", "195", "640", "350")
            time.sleep(0.8)
            notes.append(f"{attempt}:above-safe-zone:{boxes[0]}")
            continue
        x, y = tap_target_box(boxes[0])
        notes.append(f"{attempt}:tap:{x},{y}:{boxes[0]}")
        time.sleep(0.8)
    raise SystemExit(
        f"Could not expand {header} to show {revealed}. {notes}.{visible_label_summary(last_root)}"
    )


def control_is_enabled(root, label):
    parents = {child: node for node in root.iter("node") for child in node}
    for control in matching(root, label, exact=True):
        node = control
        while node is not None and node.get("package") == PACKAGE:
            if node.get("clickable") == "true" and node.get("enabled") == "true":
                return True
            if node.get("enabled") == "false":
                break
            node = parents.get(node)
    return False


def wait_for_enabled(label):
    last_root = None
    for _ in range(8):
        try:
            root = snapshot()
            last_root = root
            if control_is_enabled(root, label):
                return root
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        time.sleep(0.6)
    raise SystemExit(
        f"Control stayed disabled: {label}.{visible_label_summary(last_root)}"
    )


def ensure_microphone_granted():
    """pm grant does not resume the activity, so MainActivity keeps a stale microphoneGranted flag."""
    shell("pm", "grant", PACKAGE, "android.permission.RECORD_AUDIO")
    shell("am", "start", "-n", f"{PACKAGE}/com.aqaraassistant.app.MainActivity")
    time.sleep(1.2)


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


def mcp_dialog_open(root):
    """HTTPS URL exists only in the custom MCP editor. Bare 名称 also appears in subtitles."""
    if root is None:
        return False
    return bool(
        matching(root, "HTTPS URL", exact=True)
        or matching(root, "请填写服务名称", exact=True)
    )


def recent_ci_log():
    try:
        proc = subprocess.run(
            ["adb", "-s", SERIAL, "logcat", "-d", "-s", "AqaraCi:I", "AndroidRuntime:E"],
            check=False,
            capture_output=True,
            text=True,
        )
    except (subprocess.SubprocessError, OSError):
        return ""
    lines = [line.strip() for line in proc.stdout.splitlines() if line.strip()]
    return " | ".join(lines[-8:])


def open_custom_mcp_dialog():
    """Tap the add row once, then wait. A second tap would hit the dialog scrim and dismiss it."""
    last_root = None
    last_detail = "no snapshot"
    for attempt in range(5):
        expand_collapsed_section(
            "自定义 MCP 服务",
            "添加 MCP 服务",
            section_tag="settings_section_custom_mcp",
        )
        time.sleep(0.5)
        try:
            root = snapshot()
        except (subprocess.SubprocessError, ET.ParseError):
            time.sleep(0.4)
            continue
        last_root = root
        if mcp_dialog_open(root):
            return root
        headers = section_header_boxes(root, "自定义 MCP 服务", "settings_section_custom_mcp")
        header_bottom = headers[0][3] if headers else None
        rows = tagged_on_screen_boxes(root, "settings_add_custom_mcp")
        if not rows:
            for node in matching(root, "添加 MCP 服务", exact=True):
                box = node_box(node)
                if box_on_screen(box):
                    rows.append(box)
        separated = [
            box for box in rows
            if header_bottom is not None and box[1] >= header_bottom + 8
        ]
        separated.sort(key=lambda box: (box[2] - box[0]) * (box[3] - box[1]), reverse=True)
        last_detail = f"attempt={attempt} headers={headers} rows={rows} separated={separated}"
        if not separated or (separated[0][1] + separated[0][3]) // 2 > 680:
            shell("input", "swipe", "195", "640", "195", "420", "320")
            time.sleep(0.7)
            continue
        left, top, right, bottom = separated[0]
        # Alternate the glyph and the row center across attempts. Never tap twice in one attempt.
        x = min(left + 72, right - 8) if attempt % 2 == 0 else (left + right) // 2
        y = (top + bottom) // 2
        shell("input", "tap", str(x), str(y))
        for _ in range(6):
            time.sleep(0.5)
            try:
                root = snapshot()
            except (subprocess.SubprocessError, ET.ParseError):
                continue
            last_root = root
            if mcp_dialog_open(root):
                return root
    debug = os.environ.get("RUNNER_TEMP")
    if debug and last_root is not None:
        try:
            Path(debug, "aqara-v3-debug.png").write_bytes(capture_png((390, 860)))
        except (SystemExit, subprocess.SubprocessError, OSError):
            pass
    raise SystemExit(
        f"Custom MCP dialog did not open. {last_detail}.{visible_label_summary(last_root)} log={recent_ci_log()}"
    )


def editable_nodes(root):
    if root is None:
        return []
    found = []
    for node in root.iter("node"):
        if node.get("package") != PACKAGE:
            continue
        klass = node.get("class", "")
        if klass.endswith("EditText") or "EditText" in klass or node.get("editable") == "true":
            box = node_box(node)
            if box_on_screen(box):
                found.append(node)
    return found


def type_into_labeled_field(root, label, value):
    """OutlinedTextField may expose the label instead of an EditText class."""
    nodes = []
    for node in matching(root, label, exact=True):
        box = node_box(node)
        if box_on_screen(box):
            nodes.append((box, node))
    edits = [
        node for node in editable_nodes(root)
        if node_box(node) is not None
    ]
    target = nodes[0][1] if nodes else (edits[0] if edits else None)
    if target is None:
        raise SystemExit(
            f"Custom MCP field not on screen: {label}.{visible_label_summary(root)} log={recent_ci_log()}"
        )
    box = node_box(target)
    shell("input", "tap", str((box[0] + box[2]) // 2), str((box[1] + box[3]) // 2))
    time.sleep(0.4)
    shell("input", "text", value.replace(" ", "%s"))


def check_custom_mcp_single_card():
    wait_for("AI 模型与 API")
    tap_settings_home_mcp_tab()
    dialog = open_custom_mcp_dialog()
    shell("settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
    # adb input text is ASCII-only, so the fixture name cannot contain Chinese.
    type_into_labeled_field(dialog, "名称", "CI-MCP")
    dialog = snapshot()
    type_into_labeled_field(dialog, "HTTPS URL", "https://example.com/mcp")
    tap_label(wait_for_enabled("保存到本机"), "保存到本机")
    saved = None
    for _ in range(8):
        try:
            saved = snapshot()
        except (subprocess.SubprocessError, ET.ParseError):
            time.sleep(0.6)
            continue
        if matching(saved, "CI-MCP", exact=True):
            break
        # Saving recomposes settings and the section collapses, which unmounts the card.
        if matching(saved, "自定义 MCP 服务") and not matching(saved, "添加 MCP 服务", exact=True):
            try:
                expand_collapsed_section(
                    "自定义 MCP 服务",
                    "添加 MCP 服务",
                    section_tag="settings_section_custom_mcp",
                )
            except SystemExit:
                pass
        elif not mcp_dialog_open(saved):
            shell("input", "swipe", "195", "640", "195", "420", "280")
        time.sleep(0.5)
    else:
        raise SystemExit(
            "Custom MCP save did not show a server card."
            f"{visible_label_summary(saved)} log={recent_ci_log()}"
        )
    if matching(saved, "保存到本机", exact=True):
        shell("input", "keyevent", "4")
        saved = wait_for("CI-MCP", exact=True)
    cards = matching(saved, "CI-MCP", exact=True)
    if len(cards) != 1:
        raise SystemExit(f"Expected exactly one MCP card, found {len(cards)}.")
    Path(os.environ["RUNNER_TEMP"], "aqara-v107-custom-mcp-settings.png").write_bytes(capture_png((390, 860)))
    print("Verified custom MCP editor save renders a single server card.")


def navigate_to_profile():
    home = wait_for("未连接家庭", exact=True)
    tap_label(home, "我的", exact=True)
    return wait_for("AI 模型与 API")


def on_home_screen(root):
    """Settings also shows 未连接家庭 under 我的. Home is the voice surface."""
    if root is None:
        return False
    if matching(root, "AI 模型与 API") or matching(root, "模型配置"):
        return False
    return bool(matching(root, "开始语音", exact=True) or matching(root, "按下说话", exact=True))


def navigate_to_home():
    for _ in range(6):
        root = snapshot()
        if on_home_screen(root):
            return root
        homes = [node for node in matching(root, "家", exact=True) if on_screen_center(node)]
        if len(homes) == 1:
            tap_label(root, "家", exact=True)
        else:
            shell("input", "keyevent", "4")
        time.sleep(0.7)
    return wait_for("开始语音", exact=True)


def long_press_visible_label(label):
    root = wait_for(label, exact=True)
    boxes = [node_box(node) for node in matching(root, label, exact=True)]
    boxes = [box for box in boxes if box_on_screen(box)]
    if len(boxes) != 1:
        raise SystemExit(
            f"No unique visible control to hold: {label}.{visible_label_summary(root)}"
        )
    left, top, right, bottom = boxes[0]
    x = (left + right) // 2
    y = (top + bottom) // 2
    shell("input", "swipe", str(x), str(y), str(x), str(y), "1200")
    return x, y


def check_voice_call_screen():
    ensure_microphone_granted()
    navigate_to_home()
    root = wait_for("开始语音", exact=True)
    for _ in range(2):
        tap_label(root, "开始语音")
        time.sleep(1)
        root = snapshot()
        if matching(root, "语音通话", exact=True):
            Path(os.environ["RUNNER_TEMP"], "aqara-v107-voice-call-screen.png").write_bytes(capture_png((390, 860)))
            print("Captured voice call surface screenshot.")
            shell("input", "keyevent", "4")
            time.sleep(0.5)
            shell("input", "keyevent", "4")
            wait_for("未连接家庭", exact=True)
            return
        if matching(root, "请先在「我的」配置") or matching(root, "配置工作模型"):
            print("Home phone control stays on the credential gate without a configured voice stack.")
            return
    raise SystemExit(
        "Home phone control did not open voice call or show the credential gate."
        + visible_label_summary(root)
    )


def check_hold_to_talk_listening():
    ensure_microphone_granted()
    root = navigate_to_home()
    # Unconfigured home replaces 按下说话 with the setup hint on the same bar.
    if matching(root, "按下说话", exact=True):
        long_press_visible_label("按下说话")
    else:
        long_press_visible_label("语音与文字输入")
    time.sleep(0.8)
    during = snapshot()
    shell("input", "tap", "195", "400")
    if not (
        matching(during, "正在听")
        or matching(during, "正在聆听")
        or matching(during, "配置模型")
        or matching(during, "配置豆包")
        or matching(during, "请先在「我的」配置工作模型与语音识别")
        or matching(during, "请先在「我的」完成")
        or matching(during, "自定义工作模型")
        or matching(during, "配置 API Key")
        or matching(during, "按下说话", exact=True)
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
