# Ask Tomato · Customer guide

Open Tomato Live, sign in as a customer and choose **Ask Tomato** at the lower right. For a shared test login use **Sign in → Try a demo account → Customer**. Create a separate test customer if you want a private cart or want to edit a profile. Use fictional details.

## Try a conversation

For the booking test, start a new chat and send the first two rows in sequence. Skip the 7 AM and 7 PM buttons between turns. The second message corrects the first. Check that the displayed date still means tomorrow in India and the table is still for four. Choose **8 PM** for the time or **8 guests** to change the party size instead. Availability can change. During the check no seatings were listed within 3 km of Acharya. You can stop at the options without creating a reservation.

| Type | What to check |
| --- | --- |
| “bokk tabel fr 4 tmrw 7” | The assistant keeps tomorrow and four guests. Choose am or pm, or correct the request. |
| “make it 8 and near Acharya” | The assistant keeps the date and party size, offers 8 am, 8 pm or a party of eight, and checks the same 3 km campus radius as the storefront. |
| “8 pm” | If nothing is listed near campus, choose **See other areas**. Review the actual venue, address, date, time, party size and deal. Submit only with **Confirm reservation**. |
| “veg food undr 300 no paneer” | Results use vegetarian tags, price including delivery and tax for each option, and exclude paneer mentions in the name or description. The menu can be incomplete. Verify ingredients with the kitchen for allergies. |
| “Add the first one” | Check the real cart, delivery pin, tax, fees and total. “Make it two” edits the quantity. “Not that one” offers to undo the addition. |
| “Show offers” | Check the current restaurant’s codes, remaining test fee waivers and late credits. Pick an active code or type “apply coupon” followed by its code. Eligibility is checked against the cart again at confirmation. |
| “My cart” | Check the actual bill and use **Place order & pay in test mode**. Only the backend receipt confirms placement. Verify payment status separately. |
| “Track my latest order” | Read current status, ETA when available and total. **Open order** opens the existing tracking page. Try “refund status”, “show my tickets” or “report a missing item”. |
| “Use my hostel adress” | Tomato stores one saved address. The assistant can also offer addresses from your recent personal deliveries, labeled separately. It asks you to select ambiguous matches and directs you to delivery settings if a new address and pin are needed. |
| “Change my name to Mira” | Review old and new values. **Dismiss** makes no change. Only the confirmation button commits a change. |
| “My preferences” | Check current packaging, Veg Mode and Healthy Mode. Try “turn on Veg Mode” and confirm the filter change. |
| “Book a taxi” | The assistant explains the limitation and offers the relevant Tomato screens. |

Use **Reservations** or “cancel my reservation” to review seat release. “Cancel my order” shows the consequences if cancellation is still allowed. Refund status comes from the order. The assistant cannot grant discretionary refunds. Open the order to chat with support about a payment problem.

## Typing, dictation and context

Typed turns are processed in order, including follow-ups submitted while a request is pending. Network failures, malformed replies and expired sessions have visible recovery messages. If a confirmation times out, retry that same confirmation to retrieve the original receipt instead of starting another order.

A microphone button appears when the browser exposes speech recognition in a secure context. Your browser may send audio to its recognition provider. Tap to dictate, review the transcript in the same composer, then press **Send**. Microphone permission, speech services and platform support vary. Typing remains available. Don’t put passwords, codes or payment credentials in chat.

Minimizing and reopening the chat retains the conversation during this tab’s current app session. New chat, page reload, logout or changing accounts clears conversational context. Existing server carts and completed actions remain. **Local demo** uses English phrase matching, typo correction and current Tomato data. No active model credentials were available in this preview.

## Test your own microphone

1. Open the HTTPS preview in a full browser tab, for example in Chrome. Sign in as a customer, open **Ask Tomato** and choose **New chat**. Check that the message box is empty.
2. Tap the microphone beside the send arrow, labeled **Voice input**. Allow microphone access for this site and in your device settings if prompted. Speak in English and say “Book a table for two tomorrow at seven.” Pause and let recognition finish. The square stop button discards an unfinished recording.
3. Check that the words appear in the editable box. No message bubble or reply should appear yet. Change “two” to “four” (or 2 to 4). Tap the send arrow once. Check that the chat contains only your edited message and a reply for four guests. Leave any reservation unconfirmed.
4. To test denial, open site settings beside the address bar, set **Microphone** to **Block** and reload. Reopen chat and type “bokk tabel” without sending. Tap the mic. Check that the draft stays intact and a message explains that you can type. Complete the draft with “ fr 4 tmrw 7” and send. Restore the site permission to its previous setting.
5. If the mic button is absent, the browser may lack speech recognition or a secure context. Typing should still work. If recognition fails after permission is granted, check OS permissions and the browser’s speech service.

The cloud browser had no audio input device. Chromium’s permission denial was tested directly. The transcript and the absence of speech recognition were simulated. Real audio capture and recognition accuracy remain unverified.

## Where to go for other actions

- Normal checkout supports pickup, scheduled delivery, gifts and the other existing checkout features. Chat checkout covers immediate personal delivery and a coupon. The separate checkout screen has its own discount selection.
- Use **My account → Delivery address** for a new street address and map pin. Use account controls for sensitive changes. A self-service password reset and storage of live payment methods aren’t offered by this app.
- Use **Open order** for the test-card selector, live map, conversation history or escalation. No live charges, subscriptions or refunds.
- Use **Dine-in** to explore when a preferred table is full. Only restaurant-published seatings can be booked. If none are published, use a demo restaurant account and add a future seating via **Dine-in → Add seating**.

## Testing

For just the voice, typing and follow-up checks, install Python Playwright and use Chromium with the private demo running. From the project root run `BASE_URL=http://localhost:3000 python scripts/ask_voice_preview.py`. The default browser path is `/usr/bin/chromium`. Set `CHROMIUM` to override it. The checks sign in as the demo customer without submitting an order or booking. They use native Chromium permission denial, then simulate an unsupported browser and a transcript in separate sessions. The replies come from the app.

Run the backend Maven tests with the existing isolated test services. Run `node --test frontend/tests/ask.mjs` for the language and error helpers. With Playwright and Chromium installed, run `BASE_URL=http://localhost:3000 python scripts/concierge_preview.py` on the private local demo. This creates test accounts and a subsequently cancelled test order for address disambiguation. It assumes no future Acharya seating, a Dosa District demo menu, local payments and no active AI key. The microphone test simulates browser recognition. The error test injects an HTTP 502 into the browser session only.
