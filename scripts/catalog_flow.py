"""Verify menu ownership, validation, customer profiles and cart isolation with disposable actors."""
import json
import os
from urllib.request import Request, urlopen
from urllib.error import HTTPError

base = os.getenv("BASE_URL", "http://localhost:3000") + "/api/"


def call(method, path, actor=None, body=None, expected=200):
    headers = {"Content-Type": "application/json"}
    if actor:
        headers["Authorization"] = "Bearer " + actor["token"]
    raw = json.dumps(body).encode() if body is not None else None
    request = Request(base + path, raw, headers, method=method)
    try:
        with urlopen(request, timeout=15) as result:
            assert result.status == expected
            return json.load(result)
    except HTTPError as e:
        assert e.code == expected, (method, path, e.code, expected)
        assert json.load(e)["error"]["code"] == expected


point = {"lat": 12.97, "lng": 77.59}
fixtures = call("POST", "eval/actors", body={
    "customers": 2, "restaurants": 2, "riders": 0, "near": point, "rider_capacity": 2
})
shop, other = fixtures["restaurants"]
buyer, second = fixtures["customers"]
profile = call("PUT", "me", buyer, {"name": "Asha", "address": "12 MG Road", "location": point})
assert profile["address"] == "12 MG Road"
call("PUT", "restaurant", shop, {"address": "MG Road", "location": point,
     "cuisine": "Indian", "is_open": True, "prep_minutes": 18})
menu = "restaurant/menu"
food = {"name": "Masala dosa", "description": "Dosa and chutney", "image": "dosa",
        "veg": True, "available": True, "price": 180}
call("POST", menu, buyer, food, 403)
call("POST", menu, shop, dict(food, price=-1), 400)
item = call("POST", menu, shop, food)
path = menu + "/" + item["id"]
call("PUT", path, other, food, 404)
call("DELETE", path, other, expected=404)
updated = call("PUT", path, shop, dict(food, price=190))
assert updated["price"] == 190
favorite = "favorites/" + shop["id"]
assert call("POST", favorite, buyer)[0]["restaurant_id"] == shop["id"]
assert not call("POST", favorite, buyer)
line = {"item_id": item["id"], "quantity": 2}
assert call("PUT", "cart", buyer, line)[0]["quantity"] == 2
assert not call("GET", "cart", second)
call("PUT", "cart", buyer, {"item_id": "kitchen-01-0", "quantity": 1}, 409)
assert not call("PUT", "cart", buyer, dict(line, quantity=0))
call("PUT", path, shop, dict(food, available=False))
call("PUT", "cart", buyer, line, 404)
call("DELETE", path, shop)
assert item["id"] not in [i["id"] for i in call("GET", "restaurants/" + shop["id"])["menu"]]
print("Profile, kitchen settings, menu permissions, favourites and cart checks passed.")
