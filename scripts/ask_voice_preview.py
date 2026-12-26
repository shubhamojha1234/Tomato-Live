"""Read-only customer checks in the local private demo. No orders or reservations."""
import os
from urllib.parse import urlparse

from playwright.sync_api import expect, sync_playwright
from sprint_flows import base, click, button

# Simulate the browser capability and recognition results, never Tomato replies.
UNSUPPORTED = """
for (const key of ['SpeechRecognition', 'webkitSpeechRecognition'])
  Object.defineProperty(window, key, {value: undefined, configurable: true});
"""
TRANSCRIPT = """
window.SpeechRecognition = class {
  start() {
    this.timeout = setTimeout(() => {
      this.onresult({results: [[{transcript: "table for two"}]]});
      this.onend();
    }, 100);
  }
  abort() {clearTimeout(this.timeout)}
};
"""


def open_chat(browser, mode):
    context = browser.new_context(viewport={"width": 390, "height": 870})
    if mode == "denied":
        # Use Chromium's native permission manager and speech recognizer.
        context.grant_permissions([], origin=base)
    else:
        context.add_init_script(UNSUPPORTED if mode == "unsupported" else TRANSCRIPT)
    page = context.new_page()
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.set_default_timeout(25000)
    page.goto(base)
    for label in ["Sign in", "Try a demo account", "Customer", "Ask Tomato"]:
        click(page, label)
    expect(page.locator(".ask-head")).to_be_visible()
    return page, errors


def run(browser, mode):
    page, errors = open_chat(browser, mode)
    box = page.get_by_label("Message Ask Tomato")
    mic = button(page, "Voice input")
    hint = page.locator(".ask-voice-hint")
    turns = page.locator(".ask-user")
    replies = page.locator(".ask-reply")
    if mode == "denied":
        state = page.evaluate("async()=> (await navigator.permissions.query({name:'microphone'})).state")
        assert state == "denied", state
        box.fill("bokk tabel")
        mic.click()
        expect(hint).to_contain_text("type", ignore_case=True)
        print("Native microphone permission", state, "→", hint.inner_text(), flush=True)
        expect(box).to_have_value("bokk tabel")
        expect(turns).to_have_count(0)
        box.press("End")
        box.press_sequentially(" fr 4 tmrw 7")
        box.press("Enter")
        expect(replies.first).to_contain_text("7 am or 7 pm")
        print("PASS typed after denial →", replies.first.inner_text(), flush=True)
        box.fill("make it 8 and near Acharya")
        click(page, "Send message")
        expect(replies.nth(1)).to_contain_text("8 am or 8 pm")
        assert "for 4" in replies.nth(1).inner_text()
        print("PASS follow-up →", replies.nth(1).inner_text(), page.locator(".ask-option").all_inner_texts())
    elif mode == "unsupported":
        expect(mic).to_have_count(0)
        box.fill("book a table for four tomorrow at 7")
        box.press("Enter")
        expect(replies.first).to_contain_text("7 am or 7 pm")
        print("PASS simulated unsupported browser, mic hidden, typing works →", replies.first.inner_text())
    else:
        box.fill("book a")
        mic.click()
        expect(hint).to_contain_text("Review the transcript")
        expect(box).to_have_value("book a table for two")
        expect(turns).to_have_count(0)
        box.press("End")
        for _ in range(3):
            box.press("Backspace")
        box.press_sequentially("four tomorrow at 7")
        expect(box).to_have_value("book a table for four tomorrow at 7")
        expect(turns).to_have_count(0)
        expect(replies).to_have_count(0)
        click(page, "Send message")
        expect(turns).to_have_count(1)
        expect(turns.first).to_have_text("book a table for four tomorrow at 7")
        expect(replies.first).to_contain_text("7 am or 7 pm")
        assert "for 4" in replies.first.inner_text()
        print("PASS simulated transcript, edit, no auto-send, one manual send →", replies.first.inner_text())
    assert not errors, errors
    page.context.close()


if __name__ == "__main__":
    assert urlparse(base).hostname in ("localhost", "127.0.0.1")
    expect.set_options(timeout=20000)
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=os.getenv("CHROMIUM", "/usr/bin/chromium"))
        try:
            config = browser.new_context().request.get(base + "/api/config").json()
            assert config == {"demo": True, "payment_mode": "LOCAL_TEST"}
            for case in ("denied", "unsupported", "transcript"):
                run(browser, case)
        finally:
            browser.close()
