"""Playwright checks for an isolated demo database. See docs/sprint.md."""
import os
import re
import sys
from datetime import datetime, timezone, timedelta
from uuid import uuid4
from playwright.sync_api import sync_playwright, expect

base = os.getenv("BASE_URL", "http://127.0.0.1:5173")
errors = []
expect.set_options(timeout=15000)


def button(p, name):
    return p.get_by_role("button", name=name, exact=isinstance(name, str)).first


def click(p, name):
    button(p, name).click()


def account(browser, role):
    mobile = role == "Customer"
    page = browser.new_page(viewport={"width": 390 if mobile else 1320, "height": 900})
    page.set_default_timeout(18000)
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("dialog", lambda d: d.accept())
    page.on("response", lambda r: print("HTTP", r.status, r.url)
            if r.status >= 400 and r.url.startswith(base) else None)
    page.goto(base)
    click(page, "Sign in")
    click(page, "Try a demo account")
    click(page, role)
    expect(button(page, "My account")).to_be_visible()
    return page


def checkout(c):
    c.get_by_role("link", name="Order now").click()
    click(c, "Add")
    c.locator(".cartbar").click()


def ticket(c, k):
    c.wait_for_url("**/orders/*")
    return k.locator("article").filter(has_text=c.url.split("/")[-1][:8])


def payments(browser):
    c = account(browser, "Customer")
    checkout(c)
    click(c, "Place order")
    c.get_by_label("Test card").select_option("DECLINE")
    click(c, re.compile("^Pay ₹"))
    expect(c.get_by_text(re.compile("Payment failed"))).to_be_visible()
    original = c.url
    k = account(browser, "Restaurant")
    row = ticket(c, k)
    expect(button(row, "Accept order")).to_be_disabled()
    c.get_by_label("Test card").select_option("SUCCESS")
    click(c, re.compile("^Retry ₹"))
    expect(c.get_by_text("Waiting for restaurant confirmation.")).to_be_visible()
    expect(button(row, "Accept order")).to_be_enabled()
    assert c.url == original
    click(c, "Cancel order")
    expect(c.get_by_test_id("refund-status")).to_contain_text(re.compile("succeeded", re.I))
    click(k, "History")
    expect(row).to_contain_text(re.compile("Refund succeeded", re.I))
    print("PASS decline, retry on same order, kitchen payment gate, cancellation and full refund")


def support(browser):
    c = account(browser, "Customer")
    c.goto(base + "/orders")
    c.get_by_role("link", name="Get help").first.click()
    expect(c.get_by_role("dialog")).to_be_visible()
    click(c, "Close")
    c.get_by_placeholder("Ask about your order").fill("How is my refund?")
    click(c, "Send question")
    expect(c.get_by_text(re.compile("Refund status is succeeded"))).to_be_visible()
    click(c, "Get help")
    expect(c.get_by_label("Issue type")).to_have_value("PAYMENT_ISSUE")
    detail = "Please confirm refund " + uuid4().hex[:8]
    c.get_by_label("What happened?").fill(detail)
    click(c, "Submit ticket")
    item = c.locator("article").filter(has_text=detail)
    expect(item.get_by_text("Open", exact=True)).to_be_visible()
    a = account(browser, "Admin")
    report = a.locator("article").filter(has_text=detail)
    click(report, "Resolve ticket")
    answer = "Full refund confirmed for this order."
    a.get_by_label("Resolution for the customer").fill(answer)
    click(a, "Send resolution")
    expect(report).to_have_count(0)
    click(a, "Resolved")
    expect(report.get_by_text(answer)).to_be_visible()
    expect(item.get_by_text("Resolved", exact=True)).to_be_visible()
    expect(item.get_by_text(answer)).to_be_visible()
    c.reload()
    expect(item.get_by_text(answer)).to_be_visible()
    print("PASS order list, assistant suggestion, ticket, admin resolution and customer status")


def pickup(browser):
    k = account(browser, "Restaurant")
    click(k, "Pickup slots")
    local = timezone(timedelta(hours=5, minutes=30))
    slot = datetime.now(local) + timedelta(minutes=60 + uuid4().int % 1200)
    k.get_by_label("Pickup date and time (IST)").fill(slot.strftime("%Y-%m-%dT%H:%M"))
    dialog = k.get_by_role("dialog")
    dialog.get_by_label("Capacity").first.fill("2")
    with k.expect_response(lambda r: r.request.method == "POST" and "/pickup-slots" in r.url) as response:
        click(dialog, "Add slot")
    assert response.value.ok, response.value.text()
    sid = response.value.json()["id"]
    row = dialog.locator("form").filter(has_text="0 booked · 2 left").first
    row.get_by_label("Capacity").fill("1")
    click(row, "Save")
    expect(dialog.get_by_text("0 booked · 1 left").first).to_be_visible()
    click(dialog, "Close")
    c = account(browser, "Customer")
    checkout(c)
    click(c, "Pickup")
    expect(button(c, "Place order")).to_be_disabled()
    c.get_by_label("Pickup time").select_option(sid)
    expect(c.locator(".bill")).to_contain_text("Restaurant pickupFree")
    click(c, "Place order")
    click(c, re.compile("^Pay ₹"))
    expect(c.get_by_text("Scheduled pickup", exact=True)).to_be_visible()
    order = ticket(c, k)
    expect(order).to_contain_text("Customer pickup")
    click(order, "Accept order")
    click(order, "Ready for pickup")
    expect(c.locator(".tag.READY")).to_have_text("Ready for pickup")
    expect(c.locator(".map")).to_have_count(0)
    click(c, "Where is my order?")
    expect(c.get_by_text(re.compile("Scheduled pickup at"))).to_be_visible()
    click(order, "Mark collected")
    expect(c.locator(".tag.DELIVERED")).to_have_text("Collected")
    c.get_by_placeholder("How was the food?").fill("Pickup was quick")
    click(c, "Post review")
    expect(c.get_by_text("Review posted")).to_be_visible()
    click(k, "Pickup slots")
    expect(dialog.get_by_text("1 booked · 0 left").first).to_be_visible()
    assert c.evaluate("document.documentElement.scrollWidth <= window.innerWidth")
    print("PASS slot creation and edit, customer checkout, ready, collection, assistant and review")


if __name__ == "__main__":
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=os.environ.get("CHROMIUM") or None)
        try:
            for feature in (sys.argv[1:] or ["payments","support","pickup"]):
                {"payments": payments, "support": support, "pickup": pickup}[feature](browser)
            assert not errors, errors
        except Exception:
            for context in browser.contexts:
                for p in context.pages:
                    print(p.url, p.locator("body").inner_text()[:1600])
            print("Page errors", errors)
            raise
        finally:
            browser.close()
