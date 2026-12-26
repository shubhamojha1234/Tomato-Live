"""Run against the local private demo only. Uses a fresh customer, cancels its test order."""
import os
from pathlib import Path
from urllib.parse import urlparse
from uuid import uuid4
from playwright.sync_api import expect, sync_playwright
import features
from sprint_flows import base, button, click, errors
from storefront_flows import page_for,register

assert urlparse(base).hostname in ('localhost','127.0.0.1')
features.base=base+"/api/"
api=features.api
assert api(None,'config')=={'demo':True,'payment_mode':'LOCAL_TEST'}
expect.set_options(timeout=28000)

def ask(text,expected=None):
    box=p.get_by_label("Message Ask Tomato")
    box.fill(text)
    box.press("Enter")
    expect(p.locator(".ask-user").last).to_have_text(text)
    result=p.locator(".ask-reply").last
    expect(result).not_to_contain_text("Checking…")
    reply=result.inner_text().strip()
    print(text,"=>",reply[:240],flush=True)
    assert reply and (not expected or expected.lower() in reply.lower()),reply
    assert p.locator(".ask-panel").evaluate("el=>el.scrollWidth<=el.clientWidth+1")
    return reply

def capture(name):
    if os.getenv("ASK_CAPTURES"):
        p.screenshot(path=str(Path(os.environ["ASK_CAPTURES"])/("concierge-"+name+".png")))

def check():
    global p
    p=page_for(browser)
    p.set_default_timeout(35000)
    c=register(p,"Mira","CUSTOMER")
    other=register(p,"Other tester","CUSTOMER")
    assert not api(c,'ask/context')["model"]
    p.goto(base)
    p.evaluate("c=>sessionStorage.setItem('tomato',JSON.stringify(c))",c)
    p.reload()
    click(p,"Ask Tomato")
    expect(p.locator(".ask-head")).to_contain_text("Local demo")
    ask("bokk tabel fr 4 tmrw 7","7 am or 7 pm")
    click(p,"Close Ask Tomato")
    click(p,"Ask Tomato")
    r=ask("make it 8 and near Acharya","Acharya")
    assert "for 4" in r and "8 pm" in r and "No upcoming" in r
    capture("booking")
    ask("8 pm","other areas")
    assert not api(c,"dining/reservations")
    ask("veg food undr 300 no paneer","no paneer")
    picks=p.locator(".ask-pick")
    expect(picks.first).to_be_visible()
    for text in picks.all_inner_texts():
        assert "Veg ·" in text and "paneer" not in text.lower()
        assert float(text.split(" delivered")[0].split("₹")[-1].replace(",",""))<300
    capture("meals")
    ask("not that one","dish")
    ask("second","other choices")
    assert not api(c,"cart")
    ask("use my hostel adress","couldn’t match")
    capture("hostel")
    ask("book me a taxi","can’t")
    ask("can you change my name to Mira Rao","display name")
    assert api(c,'me')['name']=="Mira"
    ask("yes","confirmation button")
    assert api(c,'me')['name']=="Mira"
    click(p,"Confirm name change")
    expect(p.locator(".ask-reply").last).to_contain_text("Mira Rao")
    assert api(c,'me')['name']=="Mira Rao"
    ask("my profile","profile")
    expect(p.locator(".ask-facts")).to_contain_text("Mira Rao")
    ask("turn on veg mode","Veg Mode")
    click(p,"Confirm filter change")
    expect(p.locator(".ask-reply").last).to_contain_text("switched on")
    ask("my preferences","filters")
    expect(p.locator(".ask-facts")).to_contain_text("On")
    ask("use Indiranagar address","saved delivery address")
    assert api(c,"me")["address"] is None
    click(p,"Dismiss")
    assert api(c,"me")["address"] is None
    api(c,"me",{"name":"Mira Rao","address":"Hostel North","location":{"lat":12.97,"lng":77.59}},method="PUT")
    o=api(c,"orders",dict(restaurant_id="kitchen-05",items=[dict(item_id="kitchen-05-0",quantity=1)],address="Hostel South",dropoff={"lat":12.99,"lng":77.60}),key=uuid4().hex)
    try:
        ask("use my hostel adress","which of these")
        expect(p.locator(".ask-option").filter(has_text="Hostel")).to_have_count(2)
        capture("ambiguous")
        ask("the second one","saved delivery address")
        expect(p.locator(".ask-review")).to_contain_text("Hostel South")
        assert api(c,'me')['address']=="Hostel North"
        click(p,"Confirm address change")
        expect(p.locator(".ask-reply").last).to_contain_text("Hostel South")
        assert api(c,"me")["address"]=="Hostel South"
        assert api(other,"me")["address"] is None
        ask("Track my last order","latest update")
        ask("what's my refund status","no refund")
        ask("show my tickets","No support tickets")
        api(other,"orders/"+o["id"],status=403)
        print("PASS account, address ambiguity, confirmation, filters, refund & tickets")
    finally:
        api(c,'orders/'+o["id"]+'/status',{'status':'CANCELLED'})
    click(p,"New chat")
    ask("veg food undr 300 no paneer","no paneer")
    ask("add the first one","draft")
    ask("show offers","Eligibility")
    ask("apply coupon NOTACODE","Coupon not found")
    ask("my cart","draft")
    ask("not that one","Remove")
    click(p,"Undo last addition")
    expect(p.locator(".ask-reply").last).to_contain_text("Last addition removed")
    assert not api(c,"cart")
    click(p,"New chat")
    p.route("**/api/meal/suggest",lambda r:r.fulfill(status=502,json={"error":{"message":{"detail":"broken"}}}))
    ask("veg lunch","isn’t responding")
    capture("error")
    p.unroute("**/api/meal/suggest")
    ask("veg lunch","Vegetarian")
    assert not errors,errors
    print("PASS exact prompts, correction, unsupported action, simulated malformed 502 and recovery")

def voice_and_queue():
    global p
    p=page_for(browser)
    p.add_init_script("""window.SpeechRecognition=class {
      start(){setTimeout(()=>{this.onresult({results:[[{transcript:'veg lunch'}]]});this.onend()},100)}
      abort(){}
    }""")
    p.goto(base)
    c=api(None,"auth/demo?role=CUSTOMER",{})
    p.evaluate("c=>sessionStorage.setItem('tomato',JSON.stringify(c))",c)
    p.reload()
    click(p,"Ask Tomato")
    click(p,"Voice input")
    box=p.get_by_label("Message Ask Tomato")
    expect(box).to_have_value("veg lunch")
    expect(p.locator(".ask-user")).to_have_count(0)
    pending=[]
    p.route("**/api/meal/suggest",lambda r:pending.append(r) if not pending else r.continue_())
    box.press("Enter")
    expect(p.locator(".ask-reply").last).to_contain_text("Checking")
    box.fill("no paneer")
    box.press("Enter")
    expect(p.locator(".ask-user")).to_have_count(2)
    for _ in range(100):
        if pending: break
        p.wait_for_timeout(100)
    pending[0].continue_()
    expect(p.locator(".ask-reply").last).to_contain_text("no paneer")
    expect(p.locator(".ask-reply").first).to_contain_text("Vegetarian")
    assert not errors,errors
    print("PASS simulated browser dictation, transcript review and rapid follow-up")

if __name__=="__main__":
    with sync_playwright() as pw:
        browser=pw.chromium.launch(executable_path="/usr/bin/chromium")
        try:
            check()
            voice_and_queue()
        except Exception:
            capture("failure")
            print("Browser errors",errors)
            raise
        finally:
            browser.close()
