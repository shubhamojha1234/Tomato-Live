"""Run with Playwright against a fresh demo deployment."""
import os
import re
from playwright.sync_api import sync_playwright, expect

base = os.getenv("BASE_URL", "http://localhost:3000")
errors = []


def click(p, name):
    p.get_by_role("button", name=name, exact=True).first.click(timeout=11000)


def account(browser, role, mobile=False):
    page = browser.new_page(viewport={"width": 390, "height": 844} if mobile else {"width": 1320, "height": 920})
    page.set_default_timeout(11000)
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("response", lambda r: print("HTTP",r.status,r.url) if r.status>=400 and r.url.startswith(base) else None)
    page.goto(base)
    click(page,"Sign in")
    click(page,"Try a demo account")
    click(page,role)
    expect(page.get_by_role("button", name="My account")).to_be_visible()
    return page


with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=os.environ.get("CHROMIUM") or None)
    try:
        c = account(browser, "Customer", True)
        field = c.get_by_placeholder("Search for restaurants or dishes")
        field.fill("chicken dum")
        expect(c.locator(".restaurant")).to_have_count(1)
        field.fill("")
        c.get_by_role("link",name="Order now").click()
        click(c,"Add")
        click(c,"Increase quantity")
        c.locator(".cartbar").click()
        click(c,"Place order")
        c.get_by_role("button",name=re.compile("^Pay ₹")).click()
        expect(c.get_by_text("Waiting for restaurant confirmation.")).to_be_visible()
        click(c,"Where is my order?")
        expect(c.get_by_text(re.compile("Your payment succeeded"))).to_be_visible()
        print("Customer checkout, signed payment and support OK",flush=True)
        k = account(browser,"Restaurant")
        click(k,"Accept order")
        r = account(browser,"Rider")
        click(r,"Go online")
        click(k,"Mark ready")
        click(r,"Accept")
        expect(c.get_by_text("Kabir is your rider.")).to_be_visible()
        click(r,"Mark picked up")
        expect(c.locator(".tag.PICKED_UP")).to_be_visible()
        click(r,"Mark delivered")
        expect(c.locator(".tag.DELIVERED")).to_be_visible()
        print("Kitchen, rider and live customer tracking OK",flush=True)
        c.get_by_placeholder("How was the food?").fill("Delicious biryani!")
        click(c,"Post review")
        expect(c.get_by_text("Review posted")).to_be_visible()
        click(r,"Go offline")
        admin = account(browser,"Admin")
        expect(admin.get_by_text("Completed orders")).to_be_visible()
        assert not errors, errors
        print("Review and analytics OK")
    except Exception:
        for ctx in browser.contexts:
            for page in ctx.pages:
                print(page.url, page.locator("body").inner_text()[:1300])
        print("Page errors",errors)
        raise
    finally:
        browser.close()
