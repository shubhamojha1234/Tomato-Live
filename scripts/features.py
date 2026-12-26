"""Real HTTP tests. Run on an isolated demo database with local test payments."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
import sys, json, time, os, uuid
from urllib.request import Request, urlopen
from urllib.error import HTTPError

base = os.environ.get('FEATURE_URL', 'http://127.0.0.1:8090/api/')
def uid():
    return uuid.uuid4().hex

def api(who, path, data=None, status=200, method=None, key=None):
    h = {'Content-Type':'application/json'}
    if who:
        h['Authorization']='Bearer '+who['token']
    if key:
        h['Idempotency-Key']=key
    req=Request(base+path, json.dumps(data).encode() if data is not None else None, headers=h, method=method)
    try:
        res=urlopen(req,timeout=25)
    except HTTPError as e:
        res=e
    body=res.read()
    assert res.code in (status if isinstance(status,tuple) else [status]), (path,res.code,body[:300])
    return json.loads(body or 'null')

def actor(role="CUSTOMER"):
    return api(None,"auth/register",dict(name=role.title()+" "+uid()[:5],role=role,email=uid()+"@example.com",password=uid(),location=pin))

def dish(shop,price=100,name="Tomato toast",veg=True):
    return api(shop,"restaurant/menu",dict(name=name,description="Demo",image="dosa",veg=veg,available=True,price=price))
def race(f):
    with ThreadPoolExecutor(2) as pool:
        return list(pool.map(f,range(2)))
def pay(o):
    return api(c,'payments/test/'+o['id'],{'card':'SUCCESS'})
def step(who,o,state,code=200):
    return api(who,'orders/'+o['id']+'/status',{'status':state},code)
def order(shop,item,**extras):
    return api(c,'orders',dict(restaurant_id=shop['id'],items=[line(item)],**extras),key=uid())
def line(item,n=1):
    return dict(item_id=item['id'],quantity=n)

def phase1():
    path='groups/'+api(c,'groups/'+s['id'],{})['invite']
    api(g,'groups/not-valid',status=404)
    change=dict(item_id=d['id'],delta=1)
    api(c,path+'/checkout',dest,409)
    api(g,path+'/items',dict(item_id=e['id'],delta=1),404)
    race(lambda _: api(g,path+'/items',change))
    api(c,path+'/items',change)
    api(g,path+'/items',dict(change,delta=-2,owner_id=c['id']))
    rows=api(g,path)['lines']
    assert len(rows)==1 and rows[0]['owner_id']==c['id']
    api(g,path+'/items',change)
    api(g,path+'/lock',{},403)
    api(g,path+'/revoke',{},403)
    new='groups/'+api(c,path+'/revoke',{})['invite']
    api(g,path,status=404)
    api(c,new+'/lock',{})
    api(g,new+'/items',change,409)
    api(g,new+'/checkout',dest,403)
    two=race(lambda _:api(c,new+'/checkout',dest))
    assert two[0]['id']==two[1]['id']
    o=api(c,'orders/'+two[0]['id'])
    assert o['subtotal']==200 and o['payment_status']=='PENDING'
    step(c,o,'CANCELLED')

def phase2():
    for i in (d,e):
        api(c,'combined/items',dict(item_id=i['id'],delta=1))
    q=api(c,'combined/review',dest)
    assert q['total']==374.50 and len(q['parts'])==2 and all(p['fee']==35 and p['minutes']>0 for p in q['parts'])
    req=dict(destination=dest,review=q['review'])
    api(c,'combined/checkout',dict(req,review='stale'),409,key=uid())
    key=uid()
    a,b=race(lambda _:api(c,'combined/checkout',req,key=key))
    assert a==b and len(a['orders'])==2 and not api(c,'combined/items')
    api(g,'combined/'+a['id'],status=404)
    api(c,'combined/checkout',dict(req,review='stale'),409,key=key)
    x,y=a['orders']
    pay(x)
    pay(y)
    step(c,x,'CANCELLED')
    for _ in range(25):
        if api(c,'orders/'+x['id'])['refund_status']=='SUCCEEDED':
            break
        time.sleep(.3)
    assert api(c,'orders/'+x['id'])['refund_status']=='SUCCEEDED'
    other=api(c,'orders/'+y['id'])
    assert other['status']=='PLACED' and other['refund_status']=='NONE' and other['payment_status']=='SUCCEEDED'
    step(c,y,'CANCELLED')

def phase3():
    path="restaurant/menu/"+d['id']
    opt=dict(size="Large",price=120,stock=1,veg=True,addon="Cheese",extra=30)
    api(g,path+'/variants',opt,403)
    api(s,path+'/variants',dict(opt,extra=None),400)
    a,b=api(s,path+'/variants',opt)
    assert b['price']==150 and a['price']==120
    def ids():
        return {x['id'] for x in api(None,'discover?healthy=true&veg=true&packaging=Sealed')}
    assert a['id'] not in ids()
    info=dict(calories=500,protein_g=15,packaging='Sealed')
    api(s,"restaurant/menu/"+a["id"]+"/facts",info,method="PUT")
    assert a['id'] in ids() and b['id'] not in ids()
    api(s,'restaurant/profile',dict(contact='Demo desk',photo='https://example.com/photo'),method="PUT")
    assert api(None,'restaurants/'+s['id'])['contact']=='Demo desk'
    pair=race(lambda i:api([c,g][i],'orders',dict(restaurant_id=s['id'],items=[line([a,b][i])]),(200,409),key=uid()))
    assert sum('id' in x for x in pair)==1 and a['id'] not in ids()
    step(s,next(x for x in pair if 'id' in x),'CANCELLED')
    assert a['id'] in ids()
    api(s,"restaurant/menu/"+a["id"]+"/facts",dict(info,stock=0),method='PUT')
    assert a['id'] not in ids()

def future(seconds):
    return (datetime.now(timezone.utc)+timedelta(seconds=seconds)).isoformat()

def rider_pick(o,check=None):
    r=actor('RIDER')
    route="riders/"+r['id']
    api(r,route+'/location',pin)
    pay(o)
    for st in ('ACCEPTED','READY'):
        step(s,o,st)
    for _ in range(60):
        offers=api(r,route+'/offers')['offers']
        found=next((f for f in offers if f['order_id']==o['id']),None)
        if found:
            break
        time.sleep(.15)
    assert found
    api(r,route+'/offers/'+found['offer_id']+'/accept',{})
    step(r,o,"PICKED_UP")
    if check:
        check(r)
    step(r,o,"DELIVERED")
    api(r,route+'/offline',{})
    return r

def phase4():
    code=uid()[:8].upper()
    cfg=dict(code=code,amount=20,minimum=90,expires_at=future(3600),usage_limit=1,per_customer=1)
    api(s,'restaurant/offers',dict(cfg,expires_at=future(-1)),400)
    promo=api(s,'restaurant/offers',cfg)
    req=dict(restaurant_id=s['id'],items=[line(d)],benefits=dict(code=code))
    api(c,'benefits/quote',dict(req,restaurant_id=t['id'],items=[line(e)]),409)
    assert api(c,'benefits/quote',req)['total']==119
    api(c,'orders',dict(req,benefits=dict(code=code,expected_total=1)),409,key=uid())
    results=race(lambda i:api([c,g][i],'orders',req,(200,409),key=uid()))
    assert sum('id' in x for x in results)==1
    assert api(s,'restaurant/offers')[0]['uses']==1
    step(s,next(x for x in results if 'id' in x),'CANCELLED')
    api(c,'membership',dict(confirm_test=False),400)
    api(c,'membership',dict(confirm_test=True))
    api(c,'membership',dict(confirm_test=True),409)
    req['benefits']['member']=True
    assert api(c,'benefits/quote',req)['total']==84
    o=api(c,'orders',req,key=uid())
    assert o['total']==84 and o['discount']==20
    assert api(c,'benefits/'+s['id'])['pass']['remaining']==4
    step(c,o,'CANCELLED')
    api(s,'restaurant/offers/'+promo['id']+'/pause',{})
    api(c,'benefits/quote',req,409)
    coupon_limits()
    w=api(s,'restaurant/delivery-slots',dict(starts_at=future(2),ends_at=future(3),capacity=1))
    o=order(s,d,delivery_slot_id=w['id'])
    time.sleep(3.1)
    rider_pick(o)
    assert api(c,'benefits/'+s['id'])['credits']==1
    spent=order(s,d,benefits={'credit':True})
    assert spent['discount']==30
    api(c,'benefits/quote',dict(req,benefits=dict(credit=True)),409)
    step(c,spent,'CANCELLED')

def coupon_limits():
    code=uid()[:8].upper()
    cfg=dict(code=code,amount=15,minimum=150,expires_at=future(3600),usage_limit=3,per_customer=1)
    api(s,'restaurant/offers',cfg)
    req=dict(restaurant_id=s['id'],items=[line(d)],benefits={'code':code})
    assert "Spend at least" in api(c,'benefits/quote',req,409)['error']['message']
    req['items']=[line(d,2)]
    first=api(c,'orders',req,key=uid())
    assert 'Personal' in api(c,'orders',req,409,key=uid())['error']['message']
    assert api(g,'benefits/quote',req)['discount']==15
    step(c,first,'CANCELLED')
    expired=uid()[:8].upper()
    api(s,'restaurant/offers',dict(cfg,code=expired,expires_at=future(2)))
    time.sleep(2.1)
    req['benefits']={'code':expired}
    assert 'expired' in api(c,'orders',req,409,key=uid())['error']['message']

def phase5():
    a=api(None,'auth/demo?role=ADMIN',{})
    o=order(s,d)
    for cat in ("LATE_ORDER","MISSING_ITEM","WRONG_ITEM","PAYMENT_ISSUE"):
        ticket=api(c,'orders/'+o['id']+'/tickets',dict(category=cat,description="Help with "+cat))
        path='tickets/'+ticket['id']+'/messages'
        msg=dict(action="MESSAGE",message="Help please")
        api(g,path,status=403)
        api(s,path,msg,403)
        api(c,path,dict(action="TAKEOVER"),403)
        api(c,path,msg)
        api(c,path,dict(action="ESCALATE"))
        api(c,path,dict(action="ESCALATE"),409)
        api(a,path,msg,409)
        api(a,path,dict(action="TAKEOVER"))
        api(a,path,dict(action="MESSAGE",message="Looking into it"))
        api(a,"admin/tickets/"+ticket['id']+"/resolve",dict(resolution="Issue resolved"))
        assert [m['kind'] for m in api(c,path)]==["MESSAGE","ESCALATE","TAKEOVER","MESSAGE","RESOLVED"]
        api(c,path,msg,409)
    assert api(c,"support/ask",dict(order_id=o['id'],question="Where is it?"))['answer']
    step(c,o,"CANCELLED")

def phase6():
    local=datetime.now(timezone(timedelta(hours=5,minutes=30)))
    start=(local-timedelta(hours=2)).strftime('%H:%M')
    end=(local+timedelta(hours=2)).strftime('%H:%M')
    cfg=dict(opens=start,closes=end,address='Market Street',contact='Demo',cuisine='Cafe',paused=False)
    def setup(**changes):
        api(s,'restaurant/setup',dict(cfg,**changes),method="PUT")
    api(s,'restaurant/setup',dict(cfg,opens=end),400,method="PUT")
    setup(paused=True)
    api(c,'orders',dict(restaurant_id=s['id'],items=[line(d)]),409,key=uid())
    setup(opens=end,closes=start)
    assert not api(None,'restaurants/'+s['id'])['is_open']
    setup()
    ad=api(s,'restaurant/ads',dict(headline='Demo ad'))
    path='demo-ads/'+ad['id']
    api(c,path,{})
    api(c,path+'?clicked=true',{})
    report=api(s,'restaurant/report')
    assert report['ads'][0]['views']==report['ads'][0]['clicks']==1
    api(t,'restaurant/ads/'+ad['id'],{},404)
    api(s,'restaurant/ads/'+ad['id'],{})
    api(c,path,{},404)
    x=order(s,d)
    step(c,x,'CANCELLED')
    o=order(s,dish(s,600))
    a=api(None,'auth/demo?role=ADMIN',{})
    route='rider/help/'+o['id']
    def incident(r):
        api(r,'rider/setup',dict(vehicle='Bicycle',zone='Campus'),method='PUT')
        api(c,route,dict(text='Fake'),403)
        issue=api(r,route,dict(text='Address unclear'))
        api(a,'admin/rider-help/'+issue['id'],dict(text='Try the front entrance'))
        assert api(r,'rider/report')['requests'][0]['reply']
    r=rider_pick(o,incident)
    trip=api(r,'rider/report')['trips'][0]
    assert trip['earnings']==45 and trip['incentive']==10
    api(r,route,dict(text='Late'),404)
    report=api(s,'restaurant/report')
    assert report['summary']['test_payout']==600 and report['summary']['cancellations']==1 and report['dishes'][0]['sold']==1

def phase7():
    settings=dict(starts_at=future(3500),seats=2,deal='Welcome drink')
    slot=api(s,'dining/slots',settings)
    route='dining/slots/'+slot['id']
    api(s,'dining/slots',settings,409)
    pair=race(lambda i:api([g,c][i],route+'/book',dict(count=2),(200,409)))
    assert sum('id' in x for x in pair)==1
    book=next(x for x in pair if 'id' in x)
    api(s,route,dict(count=1),409,method="PUT")
    api(t,route,dict(count=1),403,method="PUT")
    api(t,'dining/reservations/'+book['id']+'/cancel',{},409)
    api(s,'dining/reservations/'+book['id']+'/cancel',{})
    api(s,route,dict(count=3),method="PUT")
    slot2=api(c,route+'/book',dict(count=3))
    assert api(c,'dining/reservations')
    api(c,'dining/reservations/'+slot2['id']+'/cancel',{})
    name='Bowl'+''.join(chr(97+int(x,16)) for x in uid()[:8])
    item=dish(s,75,name)
    req={'text':'two veg '+name+' under ₹200'}
    before=api(c,'orders')
    suggestions=api(c,'meal/suggest',req)
    pick=suggestions[0]
    assert pick['id']==item['id'] and pick['quantity']==2 and pick['total']==192.5
    assert not api(c,'meal/suggest',{'text':name+' under ₹20'})
    inp=dict(restaurant_id=s['id'],items=[line(item,2)],total=pick['total'])
    api(c,'meal/prepare',dict(inp,total=20),409)
    result=api(c,'meal/prepare',inp)
    assert result[0]['quantity']==2
    api(c,'meal/prepare',inp,409)
    assert api(c,'orders')==before

def phase8():
    h=actor()
    flags=api(c,'prototypes/flags')
    assert all(flags.values())
    api(s,'prototypes/flags',status=403)
    api(c,'orders',dict(restaurant_id=s['id'],items=[line(d)],gift=dict(recipient='')),400,key=uid())
    o=order(s,d,gift=dict(recipient='Guest',note='Enjoy'))
    assert o['gift_recipient']=='Guest' and api(s,'orders/'+o['id'])['gift_note']=='Enjoy'
    api(g,'orders/'+o['id'],status=403)
    step(c,o,'CANCELLED')
    x=order(s,d)
    pay(x)
    step(s,x,'ACCEPTED')
    step(s,x,'READY')
    step(s,x,'CANCELLED')
    listing=next(l for l in api(g,'prototypes/rescue') if l['restaurant']==s['name'])
    assert 'address' not in listing and 'source_order' not in listing
    path='prototypes/rescue/'+listing['id']
    api(c,path,{},409)
    two=race(lambda i:api([g,h][i],path,{},(200,409)))
    assert two.count(None)==1
    train=dict(item_id=d['id'],coach='A1',seat=7)
    api(c,'prototypes/train',dict(train,seat=80),400)
    api(c,'prototypes/train',train)
    assert len(api(c,'prototypes/train'))==1 and not api(g,'prototypes/train')
    api(c,'prototypes/account',dict(department='Engineering'))
    expense={'purpose':'Team meal'}
    api(c,'prototypes/expenses/'+x['id'],expense,409)
    y=order(s,d)
    rider_pick(y)
    path='prototypes/expenses/'+y['id']
    api(c,path,expense)
    api(c,path,expense,409)
    report=api(c,'prototypes/expenses')
    assert report['expenses'][0]['total']==140 and not api(g,'prototypes/expenses')['expenses']

if __name__=='__main__':
    assert api(None,'config')['payment_mode']=='LOCAL_TEST'
    pin=dict(lat=12.97,lng=77.59)
    dest=dict(dropoff=pin,address="Test stop")
    for n in sys.argv[1:]:
        c,g,s,t=actor(),actor(),actor("RESTAURANT"),actor("RESTAURANT")
        d,e=dish(s),dish(t,190)
        globals()['phase'+n]()
        print('PASS phase',n)
