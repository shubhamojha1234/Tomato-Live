"""Playwright workflows against a separate local demo instance."""
import os, sys, re
from sprint_flows import base, click, button, expect, sync_playwright, errors
from storefront_flows import register, page_for, api, dish

def login(who,path='/'):
    p=page_for(browser)
    p.goto(base)
    p.evaluate("a=>sessionStorage.setItem('tomato',JSON.stringify(a))",who)
    p.goto(base+path)
    return p

def group():
    host=login(c,'/restaurants/kitchen-01')
    click(host,"Start group cart")
    link=host.get_by_label("Invite link").input_value()
    guest=login(g,link.removeprefix(base))
    click(guest,"Add")
    expect(guest.get_by_text("Remove")).to_be_visible()
    expect(button(host,"Lock cart")).to_be_enabled()
    expect(button(guest,"Lock cart")).to_have_count(0)
    expect(button(host,"Remove")).to_have_count(0)
    click(host,"Lock cart")
    click(host,re.compile('Place group order'))
    expect(button(host,re.compile('^Pay ₹'))).to_be_visible()
    host.on("dialog",lambda d:d.accept())
    click(host,"Cancel order")
    expect(host.locator(".tag.CANCELLED")).to_be_visible()
    print("PASS shared link, guest controls, host review, order and cancellation")

def combined():
    host=login(c,'/restaurants/kitchen-01')
    click(host,'+ Combined basket')
    expect(host.get_by_text('Combined basket · 1',exact=True)).to_be_visible()
    host.goto(base+'/restaurants/kitchen-02')
    click(host,'+ Combined basket')
    host.get_by_text('Combined basket · 2',exact=True).click()
    expect(host.get_by_text(re.compile('About .* min'))).to_have_count(2)
    click(host,'Place 2 restaurant orders')
    click(host,re.compile('with test card'))
    expect(host.get_by_text(re.compile('Payment Succeeded'))).to_have_count(2)
    for o in api(host,'GET','orders',c):
        api(host,'POST','orders/'+o['id']+'/status',c,{'status':'CANCELLED'})
    print('PASS combined basket, fees, ETA, split checkout and test payments')

def options():
    s=register(p,"Fresh "+c['id'][:6],"RESTAURANT")
    d=dish(p,s,"Power bowl",123,veg=True)
    k=login(s)
    click(k,'Manage menu')
    click(k,'Options & stock')
    k.get_by_label('Calories (kcal)').fill('420')
    k.get_by_label('Protein (g)').fill('25')
    k.get_by_label('Packaging label').select_option('Sealed')
    click(k,'Save dish facts')
    expect(k.get_by_role('dialog')).to_have_count(0)
    customer=login(c)
    customer.get_by_role('switch',name='Healthy Mode').click()
    customer.get_by_label('Packaging').select_option('Sealed')
    card=customer.locator('.restaurant').filter(has_text=s['name'])
    card.get_by_role('link').click()
    expect(customer.locator('.dish')).to_contain_text('25 g protein')
    expect(customer.get_by_text('Directions')).to_be_visible()
    assert customer.evaluate("document.documentElement.scrollWidth<=innerWidth")
    print('PASS kitchen facts, packaging, Healthy Mode, discovery and directions')

def benefits():
    from features import future,uid
    s=register(p,"Offer shop","RESTAURANT")
    d=dish(p,s,"Dosa",120)
    code=uid()[:8].upper()
    api(p,"POST","restaurant/offers",s,dict(code=code,amount=20,minimum=100,expires_at=future(3600),usage_limit=2,per_customer=1))
    api(p,"PUT","cart",c,dict(item_id=d["id"],quantity=1))
    host=login(c,"/cart")
    host.on("dialog",lambda d:d.accept())
    host.get_by_label("Coupon code").fill("MISSED")
    click(host,'Apply')
    expect(host.get_by_text(re.compile("Coupon not found"))).to_be_visible()
    expect(button(host,'Place order')).to_be_disabled()
    click(host,re.compile(code+' ·'))
    click(host,'Join for ₹99 · test only')
    host.get_by_label(re.compile('Use membership')).check()
    expect(host.locator('.bill .total')).to_contain_text('₹105')
    click(host,'Place order')
    expect(host.locator('.bill .total')).to_contain_text('₹105')
    click(host,'Cancel order')
    print('PASS invalid code, valid offer, membership waiver and order total')

def chat():
    from uuid import uuid4
    s=register(p,"Support shop","RESTAURANT")
    d=dish(p,s,"Toast",115)
    o=api(p,'POST','orders',c,dict(restaurant_id=s['id'],items=[dict(item_id=d['id'],quantity=1)]),{'Idempotency-Key':uuid4().hex})
    subject="Need help "+uuid4().hex[:8]
    api(p,'POST','orders/'+o['id']+'/tickets',c,dict(category='LATE_ORDER',description=subject))
    host=login(c,'/orders/'+o['id'])
    click(host,"Chat with support")
    host.get_by_label("Case message").fill("Please check my order")
    click(host,"Send message")
    click(host,"Escalate case")
    a=login(api(p,"POST","auth/demo?role=ADMIN",data={}))
    row=a.locator('article').filter(has_text=subject)
    click(row,"Chat with support")
    expect(row.get_by_text("Please check my order")).to_be_visible()
    click(row,"Take over")
    row.get_by_label("Case message").fill("We are checking")
    click(row,"Send message")
    expect(host.get_by_text("We are checking")).to_be_visible()
    click(row,"Resolve ticket")
    a.get_by_label("Resolution for the customer").fill("Confirmed")
    click(a,"Send resolution")
    expect(host.get_by_text("Resolved",exact=True)).to_be_visible()
    api(p,'POST','orders/'+o['id']+'/status',c,dict(status="CANCELLED"))
    print('PASS escalation, two-way chat, staff takeover and resolution')

def partners():
    s=register(p,"Merchant","RESTAURANT")
    k=login(s)
    click(k,"Business tools")
    k.get_by_label("Contact",exact=True).fill('Shop desk')
    k.get_by_label("Pause new orders").check()
    click(k,"Save kitchen")
    expect(k.get_by_text('Kitchen profile',exact=True)).to_be_visible()
    k.get_by_label('Ad headline').fill("Test campaign")
    click(k,"Create demo ad")
    expect(button(k,"Pause ad")).to_be_visible()
    expect(k.get_by_text(re.compile("test payout"))).to_be_visible()
    r=login(register(p,"Courier","RIDER"))
    click(r,"Rider tools & safety")
    r.get_by_label("Preferred area").fill("Main campus")
    click(r,"Save rider profile")
    for label in ["Emergency help","Insurance help"]:
        r.get_by_text(re.compile(label)).click()
    expect(r.get_by_text(re.compile("No emergency response"))).to_be_visible()
    expect(r.get_by_text(re.compile("No coverage"))).to_be_visible()
    print("PASS business profile, ad, test payout, rider setup and safety prototypes")

def meals():
    from features import future
    s=register(p,"Dine "+c['id'][:5],"RESTAURANT")
    d=dish(p,s,"Herby dumpling",90,veg=True)
    api(p,'POST','dining/slots',s,dict(starts_at=future(7200),seats=2,deal='Welcome drink'))
    h=login(c)
    click(h,'Dine-in')
    h.get_by_placeholder("Find a restaurant").fill(s['name'])
    click(h,'Reserve for 2')
    expect(button(h,'Reserve for 2')).to_be_disabled()
    click(h,'Cancel reservation')
    expect(button(h,'Reserve for 2')).to_be_enabled()
    click(h,'Close')
    click(h,'Meal assistant')
    h.get_by_label('Describe your meal').fill('two veg herby dumplings under ₹250')
    click(h,'Find dishes')
    click(h,'Prepare cart')
    expect(h.locator('.bill .total')).to_contain_text('₹224')
    assert not api(h,'GET','orders',c)
    print('PASS dining search, booking and cancellation, suggested cart and no orders')

def special():
    h=login(c)
    click(h,'Special orders · Demo')
    expect(h.get_by_text('Food Rescue',exact=True)).to_be_visible()
    click(h,'Train seat')
    h.get_by_label('Seat',exact=True).fill("15")
    click(h,'Save demo request')
    expect(h.get_by_text(re.compile('Demo · A1 / 15'))).to_be_visible()
    click(h,'Expenses')
    click(h,'Create demo account')
    expect(h.get_by_text(re.compile('Engineering · Expense report'))).to_be_visible()
    click(h,'Close')
    h.get_by_role('link',name='Order now').click()
    click(h,'Add')
    h.locator('.cartbar').click()
    h.get_by_label('Send as a gift').check()
    expect(button(h,'Place order')).to_be_disabled()
    h.get_by_placeholder('Recipient name').fill('Guest')
    h.get_by_placeholder('Optional gift note').fill('Congratulations')
    click(h,'Place order')
    expect(h.get_by_text(re.compile('Gift for Guest'))).to_be_visible()
    h.on("dialog",lambda d:d.accept())
    click(h,'Cancel order')
    expect(h.locator('.tag.CANCELLED')).to_be_visible()
    print('PASS demo features and gift order with required recipient')

if __name__=='__main__':
    with sync_playwright() as pw:
        browser=pw.chromium.launch(executable_path=os.environ.get("CHROMIUM") or None)
        try:
            p=page_for(browser)
            assert api(p,'GET','config')['payment_mode']=='LOCAL_TEST'
            for f in sys.argv[1:]:
                c=register(p,'Test host','CUSTOMER')
                g=register(p,'Guest','CUSTOMER')
                globals()[f]()
                for context in list(browser.contexts):
                    if context != p.context:
                        context.close()
            assert not errors, errors
        except Exception:
            for ctx in browser.contexts:
                for page in ctx.pages:
                    print(page.url, page.locator('body').inner_text()[:500])
            print(errors)
            raise
        finally:
            browser.close()
