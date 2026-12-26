"""Run on an isolated test instance. Creates new restaurants and customers."""
import os
import sys
import re
from datetime import datetime, timedelta, timezone
from uuid import uuid4

from playwright.sync_api import sync_playwright, expect
from sprint_flows import base, click, button, errors


def api(page, method, path, who=None, data=None, headers=None):
    h = dict(headers or {})
    if who:
        h["Authorization"] = "Bearer " + who["token"]
    r = page.request.fetch(base + "/api/" + path, method=method, data=data, headers=h)
    assert r.ok, (path, r.status, r.text()[:200])
    return r.json()


def register(page, name, role, lat=12.97, lng=77.59):
    return api(page, "POST", "auth/register", data={
        "role": role, "name": name, "email": uuid4().hex + "@example.com",
        "password": uuid4().hex, "location": {"lat": lat, "lng": lng}})


def dish(page, shop, name, price, veg=False, available=True, dish_id=None):
    path = "restaurant/menu" + ("/" + dish_id if dish_id else "")
    return api(page, "PUT" if dish_id else "POST", path, shop, {
        "name": name, "price": price, "description": "Test kitchen special",
        "image": "curry", "veg": veg, "available": available})


def page_for(browser):
    p = browser.new_page(viewport={"width": 390, "height": 844})
    p.set_default_timeout(18000)
    p.on("pageerror", lambda e: errors.append(str(e)))
    return p


def slot(page, shop, minutes, capacity=1):
    return api(page, "POST", "restaurant/pickup-slots", shop, {
        "starts_at": (datetime.now(timezone.utc) + timedelta(minutes=minutes)).isoformat(),
        "capacity": capacity})


def reorder(browser):
    p = page_for(browser)
    customer = register(p, "Cart tester", "CUSTOMER")
    shop = register(p, "Reorder kitchen", "RESTAURANT")
    original = [dish(p, shop, name, 100) for name in ["Pulao", "Chaat", "Roti"]]
    pickup = slot(p, shop, 90)
    order = api(p, "POST", "orders", customer, {
        "restaurant_id": shop["id"], "pickup_slot_id": pickup["id"],
        "items": [{"item_id": d["id"], "quantity": 2} for d in original]},
        {"Idempotency-Key": uuid4().hex})
    api(p, "POST", "payments/test/" + order["id"], customer, {"card": "SUCCESS"})
    for state in ["ACCEPTED", "READY", "DELIVERED"]:
        api(p, "POST", "orders/" + order["id"] + "/status", shop, {"status": state})
    dish(p, shop, "Pulao", 129, dish_id=original[0]["id"])
    dish(p, shop, "Chaat", 100, available=False, dish_id=original[1]["id"])
    api(p, "DELETE", "restaurant/menu/" + original[2]["id"], shop)
    api(p, "PUT", "cart", customer, {"item_id": "kitchen-01-0", "quantity": 1})
    writes = []
    p.on("request", lambda r: writes.append(r.url) if r.method == "POST" else None)
    p.goto(base)
    p.evaluate("account=>sessionStorage.setItem('tomato',JSON.stringify(account))", customer)
    p.goto(base + "/orders")
    click(p, "Order Again")
    dialog = p.get_by_role("dialog")
    expect(dialog).to_contain_text("Price changed")
    expect(dialog).to_contain_text("₹129")
    expect(dialog).to_contain_text("Sold out")
    expect(dialog).to_contain_text("Removed")
    expect(dialog).to_contain_text("Meghana Foods")
    click(dialog, "Keep current cart")
    assert api(p, "GET", "cart", customer)[0]["restaurant_id"] == "kitchen-01"
    click(p, "Order Again")
    click(dialog, "Replace cart")
    expect(p.get_by_role("heading", name="Your cart")).to_be_visible()
    expect(p.locator(".lineitem")).to_have_count(1)
    expect(p.locator(".lineitem")).to_contain_text("₹258")
    assert len(writes) == 1 and writes[0].endswith("/reorder"), writes
    assert len(api(p, "GET", "orders", customer)) == 1
    assert api(p, "GET", "cart", customer)[0]["quantity"] == 2
    assert p.evaluate("document.documentElement.scrollWidth <= innerWidth")
    p.close()
    print("PASS mobile reorder, item changes, keep or replace cart, quantity, no charge or new order")


def veg(browser):
    p = page_for(browser)
    label = "Garden " + uuid4().hex[:6]
    shop = register(p, label, "RESTAURANT")
    hidden = register(p, "Ineligible " + uuid4().hex[:6], "RESTAURANT")
    dish(p, hidden, "Veg Garden Special", 42)
    dish(p, hidden, "Unavailable vegetables", 30, veg=True, available=False)
    dish(p, shop, "House special", 135, veg=True)
    dish(p, shop, "Vegetarian sounding", 22)
    p.goto(base)
    switch = p.get_by_role("switch", name="Veg Mode")
    def card(r):
        return p.locator(".restaurant").filter(has_text=r["name"])
    expect(card(hidden)).to_be_visible()
    switch.click()
    expect(card(shop)).to_contain_text("From ₹135")
    expect(card(hidden)).to_have_count(0)
    expect(p.locator(".hero")).to_have_count(0)
    search = p.get_by_placeholder("Search for restaurants or dishes")
    search.fill("Vegetarian sounding")
    expect(card(shop)).to_have_count(0)
    search.fill(label)
    card(shop).get_by_role("link").click()
    expect(p.locator(".dish")).to_have_count(1)
    expect(p.locator(".dish")).to_contain_text("House special")
    p.reload()
    expect(switch).to_be_checked()
    expect(p.locator(".dish")).to_have_count(1)
    switch.click()
    expect(p.locator(".dish")).to_have_count(2)
    for width in [360, 768, 920, 1280]:
        p.set_viewport_size({"width": width, "height": 800})
        assert p.evaluate("document.documentElement.scrollWidth<=innerWidth"), width
    p.close()
    print("PASS Veg Mode hidden restaurant, search, starting price, menu, refresh, toggle off and responsive widths")


def collections(browser):
    p = page_for(browser)
    label = "Campus " + uuid4().hex[:6]
    customer = register(p, "Pickup tester", "CUSTOMER")
    shop = register(p, label, "RESTAURANT", 13.084, 77.484)
    unique = "Lunch box " + uuid4().hex[:5]
    meal = dish(p, shop, unique, 109, veg=True)
    pick = slot(p, shop, 20)
    p.goto(base)
    p.evaluate("account=>sessionStorage.setItem('tomato',JSON.stringify(account))", customer)
    p.reload()
    lunch = p.get_by_role("region", name="Lunch under ₹150")
    quick = p.get_by_role("region", name="Quick Pickup Near Acharya")
    expect(lunch).to_contain_text("per dish")
    expect(quick).to_contain_text(label)
    p.get_by_role("switch",name="Veg Mode").click()
    expect(quick).to_contain_text(label)
    click(lunch, "See all")
    dialog = p.get_by_role("dialog")
    meal_link = dialog.get_by_role("link").filter(has_text=unique)
    expect(meal_link).to_contain_text("₹109")
    meal_link.click()
    expect(p.locator(".featured-dish")).to_contain_text(unique)
    dish(p, shop, unique, 150, veg=True, dish_id=meal["id"])
    p.goto(base)
    click(lunch, "See all")
    expect(dialog).not_to_contain_text(unique)
    click(dialog, "Close")
    quick.get_by_role("link").filter(has_text=label).click()
    expect(p.locator(".collection-notice")).to_contain_text("Quick pickup")
    click(p, "Add")
    p.locator(".cartbar").click()
    expect(p.get_by_label("Pickup time")).to_have_value(pick["id"])
    click(p, "Place order")
    expect(p.get_by_label("Test card")).to_be_visible()
    p.goto(base)
    expect(lunch).to_be_visible()
    expect(quick.filter(has_text=label)).to_have_count(0)
    order = api(p, "GET", "orders", customer)[0]
    assert order["pickup_slot_id"] == pick["id"] and order["delivery_fee"] == 0
    # Verify rendering when the server has neither collection, even with a catalog.
    p.route("**/api/collections?*", lambda route: route.fulfill(json={"lunch": [], "quick_pickup": []}))
    with p.expect_response(lambda r: "/api/collections?" in r.url):
        p.reload()
    expect(p.locator(".restaurant").first).to_be_visible()
    expect(p.locator(".collection")).to_have_count(0)
    p.close()
    print("PASS current prices, Veg Mode, pickup time through checkout, full slot removed and empty sections hidden")


if __name__ == "__main__":
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=os.environ.get("CHROMIUM") or None)
        try:
            for feature in (sys.argv[1:] or ["reorder", "veg", "collections"]):
                {"reorder": reorder, "collections": collections, "veg": veg}[feature](browser)
            assert not errors, errors
        finally:
            browser.close()
