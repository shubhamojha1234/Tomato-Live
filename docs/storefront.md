# Tomato Live storefront

## Order Again

Use **My account → My orders** and choose **Order Again** on a delivered or collected order. The review shows original quantities, current prices and any sold-out or removed items. Changed unit prices are shown beside their previous values. Confirm **Add to cart** or **Replace cart**, then review the normal checkout. **Keep current cart** leaves your existing items alone.

The owner-only preview reads existing order lines and joins by dish ID and restaurant. The customer can reorder available lines even when some items are missing. A closed restaurant or an order with no remaining dishes cannot replace a cart. A revision covers both the menu comparison and the current cart. Confirmation locks the cart and relevant menu rows, recomputes the revision and rejects stale requests. A nonempty cart requires explicit replacement even when it belongs to the same restaurant. Repeating the operation has no effect on the old order, does not reuse a pickup time and never calls the order creation or payment APIs.

## Veg Mode

The storefront switch sits next to search. The preference persists in the browser. Listings, search, favourites, starting prices, category choices, menus and both collections use only available, undeleted dishes explicitly marked vegetarian by the restaurant. An unchecked or missing tag cannot qualify. A kitchen without a matching dish disappears from discovery. Turn Veg Mode off to restore normal browsing. The filter leaves order history, existing carts and restaurant management unchanged.

## Collections

The homepage requests current results on entry and refreshes them every 10 seconds while open. Each section hides independently if its result set is empty. Only open, listed kitchens with an available dish qualify.

- **Lunch under ₹150** uses the individual dish price before tax and delivery. A price of exactly ₹150 is excluded. There is no lunch-specific menu tag. All qualifying items, including sides, can appear. Different dish names appear first. **See all** opens the full list. Select a dish to highlight it on the current menu.
- **Quick Pickup Near Acharya** uses a 3 km straight-line radius around [Acharya Institute of Technology, Bengaluru](https://en.wikipedia.org/wiki/Acharya_Institute_of_Technology) at 13.0833861° N, 77.4840194° E. A restaurant must have a future slot within 30 minutes with at least one place left. The earliest available slot is shown per kitchen in India time. Open a kitchen, add a dish and select **View cart** to carry the time to checkout. The customer can choose a different available time. Only placing an order reserves a space.

To try the campus collection with a test kitchen, sign in as a restaurant you manage near campus. Use **Manage menu → Restaurant settings** to check its location and open status. Make a dish available, then add a slot about 20 minutes ahead under **Pickup slots**. Open the homepage in a separate customer tab. The preview's existing locations and menu entries were left intact. The automated tests create a separate nearby kitchen on a test database.

## Verification

The API tests in `ApiTest` cover cart conflicts, ownership, price changes, unavailability, deletions, order and payment counts, omitted tags, starting prices, the ₹150 boundary, distance, time, remaining capacity, cancellation, closed kitchens and unavailable menu items. The implementation reuses the current tables, with no schema change required.

Run these browser checks on an isolated instance with demo data. They write test accounts, orders, test payments, slots, reviews and support tickets. Playwright uses its installed Chromium by default. Set `CHROMIUM` to use another local executable.

```sh
export BASE_URL=http://localhost:3000
python scripts/storefront_flows.py
python scripts/sprint_flows.py
python scripts/browser_flow.py
```
