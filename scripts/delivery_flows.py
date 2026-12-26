"""Exercise scheduled delivery in a demo instance with an isolated database."""
import os
import re
from datetime import datetime, timedelta, timezone
from playwright.sync_api import sync_playwright, expect
from uuid import uuid4
from storefront_flows import api, base, dish, page_for, register
from sprint_flows import account, button, checkout, click, errors, ticket


def scheduled(browser):
    kitchen = account(browser, "Restaurant")
    click(kitchen, "Delivery windows")
    dialog = kitchen.get_by_role("dialog")
    # Find an unused future window so this can be rerun on the same test database.
    expect(dialog.get_by_text("Upcoming windows")).to_be_visible()
    local = timezone(timedelta(hours=5, minutes=30))
    start = (datetime.now(local) + timedelta(hours=3)).replace(minute=0, second=0, microsecond=0)
    for _ in range(50):
        dialog.get_by_label("Delivery start (IST)").fill(start.strftime("%Y-%m-%dT%H:%M"))
        dialog.get_by_label("Capacity").first.fill("2")
        with kitchen.expect_response(lambda r: r.request.method == "POST" and "/delivery-slots" in r.url) as response:
            click(dialog, "Add window")
        if response.value.status != 409:
            break
        start += timedelta(hours=1)
    assert response.value.ok, response.value.text()
    sid = response.value.json()["id"]
    stamp = start.strftime("%I:%M").lstrip("0")
    row = dialog.locator("form").filter(has_text=stamp).filter(has_text="0 booked · 2 left").first
    row.get_by_label("Capacity").fill("1")
    with kitchen.expect_response(lambda r: r.request.method == "PUT" and sid in r.url) as resized:
        click(row, "Save")
    assert resized.value.ok
    expect(dialog.get_by_text("0 booked · 1 left").first).to_be_visible()
    click(dialog, "Close")
    print("PASS restaurant creates and resizes the delivery window")
    customer = account(browser, "Customer")
    checkout(customer)
    expect(button(customer, "As soon as possible")).to_have_attribute("aria-pressed", "true")
    click(customer, "Schedule delivery")
    place = button(customer, "Place order")
    expect(place).to_be_disabled()
    customer.get_by_label("Delivery window").select_option(sid)
    expect(place).to_be_enabled()
    assert customer.evaluate("document.documentElement.scrollWidth <= innerWidth")
    place.click()
    click(customer, re.compile("^Pay ₹"))
    order = ticket(customer, kitchen)
    expect(order).to_contain_text("Dispatch scheduled")
    click(order, "Accept order")
    click(order, "Mark ready")
    expect(customer.get_by_text("Ready for scheduled dispatch")).to_be_visible()
    expect(customer.locator(".window-details")).to_contain_text("Rider matching starts")
    expect(customer.locator(".map")).to_have_count(0)
    click(customer, "Where is my order?")
    expect(customer.get_by_text(re.compile("Scheduled delivery from"))).to_be_visible()
    assert customer.evaluate("document.documentElement.scrollWidth <= innerWidth")
    print("PASS mobile checkout, test payment, kitchen readiness and scheduled tracking")
    another = page_for(browser)
    guest = register(another, "Second customer", "CUSTOMER")
    another.goto(base)
    another.evaluate("a=>sessionStorage.setItem('tomato',JSON.stringify(a))", guest)
    another.reload()
    checkout(another)
    click(another, "Schedule delivery")
    option = another.locator(f'option[value="{sid}"]')
    expect(option).to_have_js_property("disabled", True)
    expect(option).to_contain_text("Full")
    expect(button(another, "Place order")).to_be_disabled()
    click(customer, "Cancel order")
    expect(customer.get_by_test_id("refund-status")).to_contain_text(re.compile("succeeded", re.I))
    expect(option).to_have_js_property("disabled", False, timeout=22000)
    expect(option).to_contain_text("1 left")
    print("PASS full window unavailable, cancellation, test refund and space restored")


def timed_handoff(browser):
    """Watch the real clock cross the dispatch time on two open dashboards."""
    rider = account(browser, "Rider")
    customer = page_for(browser)
    user = register(customer, "Delivery tester", "CUSTOMER")
    shop = register(customer, "Timed kitchen " + uuid4().hex[:6], "RESTAURANT")
    meal = dish(customer, shop, "Masala dosa", 120)
    customer.goto(base)
    customer.evaluate("a=>sessionStorage.setItem('tomato',JSON.stringify(a))", user)
    click(rider, "Go online")
    # The customer and restaurant share a pin, so the approach allowance is the entire lead.
    start = datetime.now(timezone.utc) + timedelta(seconds=215)
    window = api(customer, "POST", "restaurant/delivery-slots", shop, {
        "starts_at": start.isoformat(), "ends_at": (start + timedelta(minutes=30)).isoformat(),
        "capacity": 1})
    order = api(customer, "POST", "orders", user, {
        "restaurant_id": shop["id"], "delivery_slot_id": window["id"],
        "items": [{"item_id": meal["id"], "quantity": 1}]}, {"Idempotency-Key": uuid4().hex})
    due = datetime.fromisoformat(order["dispatch_at"].replace("Z", "+00:00"))
    path = "orders/" + order["id"]
    api(customer, "POST", "payments/test/" + order["id"], user, {"card": "SUCCESS"})
    for status in ("ACCEPTED", "READY"):
        api(customer, "POST", path + "/status", shop, {"status": status})
    customer.goto(base + "/" + path)
    expect(customer.get_by_text("Ready for scheduled dispatch")).to_be_visible()
    expect(button(rider, "Accept")).to_have_count(0)
    assert datetime.now(timezone.utc) < due
    print("PASS ready order waits with an online rider and no early offer")
    offer = rider.locator("article").filter(has_text=shop["name"])
    expect(offer.locator(".window-label")).to_be_visible(timeout=50000)
    delay = (datetime.now(timezone.utc) - due).total_seconds()
    assert 0 <= delay < 15, delay
    click(offer, "Accept")
    expect(customer.get_by_text("Kabir is your rider.")).to_be_visible()
    expect(button(customer, "Cancel order")).to_have_count(0)
    click(rider, "Mark picked up")
    expect(customer.locator(".tag.PICKED_UP")).to_be_visible()
    click(rider, "Mark delivered")
    expect(customer.locator(".tag.DELIVERED")).to_be_visible()
    click(rider, "Go offline")
    print(f"PASS rider saw the window {delay:.1f}s after dispatch was due, live tracking and delivery")


if __name__ == "__main__":
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=os.environ.get("CHROMIUM") or None)
        try:
            scheduled(browser)
            timed_handoff(browser)
            assert not errors, errors
        except Exception:
            for context in browser.contexts:
                for page in context.pages:
                    print(page.url, page.locator("body").inner_text()[:1200])
            print("Page errors", errors)
            raise
        finally:
            browser.close()
