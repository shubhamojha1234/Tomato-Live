# Tomato Live private preview

Use **Sign in → Try a demo account** in separate tabs for each role. The customer, restaurant, rider and admin profiles are shared demo accounts. For two people in a group, use **Create account** for at least one of them so their customer IDs differ. Use fictional names, contact details and addresses. The test card never moves real money.

## Customer

Open **Ask Tomato** for the [booking conversation and microphone test](ask-tomato.md). Both tests can be run without confirming a booking.

1. Open a restaurant. Select **Start group cart**, copy the invite and open it in another browser profile with its own customer login. Each participant can update their own picks. Use **Revoke & replace link** to invalidate the old URL, including for existing guests. Current dishes stay in the group. The host locks the cart, checks the delivery address and confirms placement. Checkout leads to a separate test payment.
2. For a combined delivery, use **+ Combined basket** under dishes in two restaurants. Open **Combined basket**. Review the quantities, taxes, fees and estimates for both, then confirm. Test payment is a separate action. Open either restaurant order to track, cancel or get help. Try cancelling one while both are still placed. **View combined checkout** shows the other order independently.
3. Use the regular **Add** button for the personal cart. This is where pickup, delivery scheduling, gifts, coupons, membership and late credits are available. Choose **Delivery → Schedule delivery** for a restaurant-created arrival window. **As soon as possible** is the default. Pickup shows a separate set of slots and bypasses riders. Select **Send as a gift** for a delivery, change the address to the recipient’s destination and add their name and an optional note.
4. In a single-shop cart, try a code from **Offers & credits**. Check the discount and final total before placing the order. **Join for ₹99** requires confirmation and creates a simulated pass for five standard fee waivers in 30 days. No auto-renewal. A scheduled delivery completed past its window gives one ₹30 test credit. Cancellation restores applied benefits.
5. Open an order. Use **Get help** to send a report, then **Chat with support** and **Escalate case**. The automatic order assistant remains separate. Read the final reply in **Conversation history**.
6. On the storefront, combine Veg Mode, Healthy Mode and packaging filters. The latter two may be empty until a restaurant enters facts. Healthy Mode applies per-serving filters. It requires both restaurant-provided values, at most 500 kcal and at least 15 g of protein. The extra collections require eligible dishes. Variants with paid add-ons show their total price.
7. Select **Dine-in**, choose a date, party size and seating, review any restaurant deal and reserve. Manage cancellations in the same panel. The restaurant must publish a future seating first. There are no bill payments.
8. Use **Meal assistant** and try “two veg dosas under ₹350”. Review the options and total. **Prepare cart** changes only your personal cart after any replacement confirmation. Review and explicitly place the order yourself. Menu matching uses local text ranking and simple English quantity, vegetarian and budget cues. Check ingredients, allergens and dietary requirements directly with the restaurant.
9. **Special orders · Demo** offers three separate simulations. Use Train seat with fictional coach and seat details. For Expenses, create a department profile, choose a completed meal and enter a test purpose. The report is per account. Rescue shows a demo claim button only when another customer’s eligible delivery was recently marked ready and then cancelled. No sale, dispatch, real railway request or reimbursement occurs.

## Restaurant

- Register a restaurant account or choose the same demo restaurant as your customer. **Business tools** saves contact, address, daily business hours in IST and a pause switch. Use **Manage menu → Restaurant settings** for the location pin. Changes affect all accounts using this restaurant.
- Use **Manage menu** to add dishes and **Options & stock** for calories, protein, packaging, size, stock and a paid add-on. Save the original and add-on nutrition separately. Enter only values you can verify. **Photo & contact** accepts an HTTPS photo URL.
- Add future windows using **Delivery windows** and **Pickup slots**. Try capacity one. Use **Dine-in** for a one-hour seating with a deal and seat capacity. Each panel manages its own capacity.
- **Offers** creates a funded code with expiry, minimum, total and personal limits. **Business tools** shows historical sales, cancellations, dish sales, a simulated net item payout and demo listing performance. No payment or public ad service is connected.
- Accept a paid order and mark it ready. Mark customer pickup collected when handed over. For a delivery, the dispatch worker matches a rider when ready and due. A scheduled delivery waits for its calculated matching time.

## Rider and admin

- Rider → **Rider tools & safety**. Save a vehicle and area. Go online using the manual demo pin near the restaurant. Accept an offer, mark pickup, use **Get delivery help**, then mark delivery. The rider panel shows test amounts and admin replies. Safety pages are informational prototypes only.
- Admin → **Support tickets**. Open the relevant conversation, take over, send a reply and resolve the case. Escalated cases appear first. **Rider requests** appears when a rider has an open request. The dashboard also shows operational and payment metrics.

## Test boundaries

Use an isolated instance for automated tests. These commands create test users, change demo data and place simulated orders. Set BASE_URL to the storefront and FEATURE_URL to the API root ending in /api/. Use demo mode and LOCAL_TEST payments. Specify CHROMIUM if using a system browser.

```sh
python scripts/features.py 1 2 3 4 5 6 7 8
python scripts/feature_ui.py group combined options benefits chat partners meals special
python scripts/sprint_flows.py
python scripts/browser_flow.py
python scripts/delivery_flows.py
python scripts/storefront_flows.py
```

See the [feature checklist](feature-checklist.md) for the verification record and partner dependencies.
