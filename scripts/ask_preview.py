"""Local preview acceptance tests. Creates test customers and uses demo seats only."""
import os, re
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import expect, sync_playwright
from sprint_flows import base, button, click, errors
from storefront_flows import page_for, register
import features

assert urlparse(base).hostname in ("localhost","127.0.0.1")
features.base = base + "/api/"
api = features.api
assert api(None, "config") == {"demo":True, "payment_mode":"LOCAL_TEST"}
ist = timezone(timedelta(hours=5,minutes=30))
tomorrow = (datetime.now(ist)+timedelta(days=1)).date().isoformat()
kitchen=api(None,"auth/demo?role=RESTAURANT&kitchen=kitchen-05",{})
demo=api(None,"auth/demo?role=CUSTOMER",{})
assert kitchen["name"]=="Dosa District"
def fixtures(guest):
    # Use restaurant-authored slots. Never resize or overwrite pre-existing ones.
    slots=api(kitchen,"dining/slots")
    result=[]
    for h in (19,20,21):
        t=datetime.fromisoformat(tomorrow+"T"+str(h)+":00:00+05:30")
        s=next((s for s in slots if datetime.fromisoformat(s["starts_at"])==t),None)
        if not s:
            s=api(kitchen,"dining/slots",{"starts_at":t.isoformat(),"seats":4,"deal":"Ask Tomato · Demo seating"})
        assert s["deal"]=="Ask Tomato · Demo seating"
        if h==19 and s.get("remaining",4)==4:
            api(guest,"dining/slots/"+s["id"]+"/book",{"count":4})
        result.append(s)
    return result

def login(p,c):
    p.goto(base)
    p.evaluate("c=>sessionStorage.setItem('tomato',JSON.stringify(c))", c)
    p.reload()
    click(p,"Ask Tomato")
    expect(p.locator(".ask-head")).to_contain_text("Local demo")
    assert p.evaluate("document.documentElement.scrollWidth<=innerWidth")

def shot(p,name):
    if os.getenv("ASK_CAPTURES"):
        p.screenshot(path=str(Path(os.environ["ASK_CAPTURES"])/("ask-"+name+".png")))
    assert p.locator(".ask-panel").evaluate("el=> el.scrollWidth<=el.clientWidth+1")
def say(p,text):
    box=p.get_by_label("Message Ask Tomato")
    box.fill(text)
    box.press("Enter")
    expect(p.locator(".ask-user").last).to_have_text(text)
    expect(p.locator(".ask-reply").last).not_to_contain_text("Checking…")
def review(p,label):
    expect(p.locator(".ask-review")).to_contain_text(label)
    expect(p.locator(".ask-review")).to_have_count(1)
def receive(p,kind):
    expect(p.locator(".ask-receipt")).to_contain_text(kind+" ID")
    id=p.locator(".ask-receipt span").inner_text()
    assert re.fullmatch("[0-9a-f-]{36}",id)
    return id
def submit(p,txt):
    with p.expect_request("**/api/ask/confirm") as req:
        button(p,txt).evaluate("b=>{b.click();b.click()}")
    return req.value.post_data_json

def meal(p,c,guest):
    shot(p,"welcome")
    say(p,"Find a veg meal under ₹300 near MG Road")
    picks=p.locator(".ask-pick")
    expect(picks.first).to_be_visible()
    assert all("Veg ·" in t and "MG Road" in t for t in picks.all_inner_texts())
    shot(p,"picks")
    say(p,"Add the first one")
    review(p,"Test checkout")
    assert "Dosa District" in p.locator(".ask-review").inner_text()
    say(p,"Make it two")
    review(p,"2 ×")
    p.locator(".ask-qty button").first.click()
    review(p,"1 ×")
    # A concurrent edit invalidates the displayed total and requires another review.
    line=api(c,"cart")[0]
    api(c,"cart",{"item_id":line["item_id"],"quantity":2},method="PUT")
    click(p,"Place order & pay in test mode")
    expect(p.locator(".ask-reply").last).to_contain_text("Previous total")
    review(p,"2 ×")
    assert not api(c,"orders")
    say(p,"Make it one")
    review(p,"1 ×")
    print("PASS concurrent cart edit required fresh confirmation")
    say(p,"yes")
    review(p,"Test checkout")
    assert not api(c,"orders")
    shot(p,"cart")
    req=submit(p,"Place order & pay in test mode")
    oid=receive(p,"Order")
    expect(p.locator(".ask-receipt")).to_contain_text("Test payment · Succeeded")
    assert api(c,"ask/confirm",req)["id"]==oid
    assert len(api(c,"orders"))==1 and not api(c,"cart")
    order=api(c,"orders/"+oid)
    menu=api(c,"restaurants/kitchen-05")["menu"]
    item=next(i for i in menu if i["id"]==order["items"][0]["item_id"])
    assert item["veg"] and item["available"] and order["total"]<300
    assert order["total"]==order["tax"]+order["subtotal"]+order["delivery_fee"]
    assert order["payment_status"]=="SUCCEEDED"
    api(guest,"orders/"+oid,status=403)
    api(guest,"ask/review",{"action":"CANCEL_ORDER","id":oid},404)
    api(guest,"ask/confirm",req,404)
    print("PASS veg, location, real prices, quantity, explicit payment confirmation, retry and ownership",oid,item["name"],order["total"])
    return order

def tables(p,c,guest,slots):
    click(p,"New chat")
    say(p,"Book a table at Dosa District tomorrow at 7 pm")
    expect(p.locator(".ask-reply").last).to_contain_text("How many")
    say(p,"four")
    expect(p.locator(".ask-reply").last).to_contain_text("unavailable")
    expect(p.locator(".ask-option")).to_have_count(2)
    shot(p,"alternative")
    p.locator(".ask-option").first.click()
    review(p,"Party of 4")
    shot(p,"table")
    assert not api(c,"dining/reservations")
    req=submit(p,"Confirm reservation")
    bid=receive(p,"Reservation")
    results=features.race(lambda _:api(c,"ask/confirm",req))
    assert {r["id"] for r in results}=={bid}
    rows=api(c,"dining/reservations")
    assert len(rows)==1 and rows[0]["slot_id"]==slots[1]["id"] and rows[0]["party"]==4
    api(guest,"ask/confirm",req,404)
    say(p,"cancel my reservation")
    review(p,"releases your seats")
    assert not api(c,"dining/reservations")[0]["cancelled"]
    click(p,"Confirm reservation cancellation")
    assert receive(p,"Reservation")==bid
    assert api(c,"dining/reservations")[0]["cancelled"]
    click(p,"New chat")
    say(p,"Reserve a table for 4 at Dosa District tomorrow at 9 pm")
    review(p,"Party of 4")
    other=api(guest,"dining/slots/"+slots[2]["id"]+"/book",{"count":4})
    try:
        click(p,"Confirm reservation")
        expect(p.locator(".ask-reply").last).to_contain_text("no longer has enough seats")
        expect(p.locator(".ask-option")).to_have_count(1)
        expect(p.locator(".ask-option")).to_contain_text("8:00")
        assert len(api(c,"dining/reservations"))==1
        shot(p,"stale-seat")
    finally:
        api(guest,"dining/reservations/"+other["id"]+"/cancel",{})
    print("PASS availability change during review blocked the booking and offered the remaining slot")
    print("PASS full slot, actual alternatives, booking, duplicate clicks, owner check and cancellation",bid)

def support(p,c,order):
    click(p,"New chat")
    p.set_viewport_size({"width":1340,"height":890})
    say(p,"Track my latest order")
    expect(p.locator(".ask-box")).to_contain_text(order["id"][:8])
    say(p,"Report a missing item")
    name=order["items"][0]["name"]
    p.locator(".ask-option").filter(has_text=name).click()
    review(p,"Missing item")
    path="orders/"+order["id"]+"/tickets"
    assert not api(c,path)
    shot(p,"support")
    req=submit(p,"Submit ticket")
    tid=receive(p,"Ticket")
    assert api(c,"ask/confirm",req)["id"]==tid
    tickets=api(c,path)
    assert len(tickets)==1 and tickets[0]["id"]==tid and tickets[0]["category"]=="MISSING_ITEM" and name in tickets[0]["description"]
    print("PASS tracking and confirmed missing item report on existing order",tid)
    say(p,"Cancel my order")
    review(p,"test refund")
    assert api(c,"orders/"+order["id"])["status"]=="PLACED"
    click(p,"Confirm order cancellation")
    assert receive(p,"Order")==order["id"]
    assert api(c,"orders/"+order["id"])["status"]=="CANCELLED"
    print("PASS confirmed order cancellation")
def normal(p,c):
    click(p,"Close Ask Tomato")
    p.goto(base+"/restaurants/kitchen-05")
    click(p,"Add")
    p.locator(".cartbar").click()
    click(p,"Place order")
    p.wait_for_url("**/orders/*")
    order=api(c,"orders/"+p.url.split("/")[-1])
    assert order["payment_status"]=="PENDING"
    api(c,"orders/"+order["id"]+"/status",{"status":"CANCELLED"})
    print("PASS normal restaurant, personal cart and existing checkout")
if __name__=="__main__":
    with sync_playwright() as pw:
        browser=pw.chromium.launch(executable_path="/usr/bin/chromium")
        p=page_for(browser)
        p.set_default_timeout(22000)
        p.on("pageerror",lambda e:print("Browser error",e))
        try:
            c=register(p,"Ask Preview","CUSTOMER")
            guest=register(p,"Ask Guest","CUSTOMER")
            slots=fixtures(guest)
            login(p,c)
            order=meal(p,c,guest)
            tables(p,c,guest,slots)
            support(p,c,order)
            normal(p,c)
            assert not errors, errors
        except Exception:
            print(p.locator("body").inner_text()[-560:])
            if os.getenv("ASK_CAPTURES"):
                p.screenshot(path=os.environ["ASK_CAPTURES"]+"/ask-problem.png")
            raise
        finally:
            browser.close()
