# Private Messages

A simple, private SMS app for a Poco M3 (MIUI), works on any Android 8+ phone.
It can be set as the phone's **main SMS app**.

- **Messages** – every SMS, read and reply, SIM 1 / SIM 2 choice
- **Bank** – only bank messages; credits in green (+₹500), debits in red, today's total received
- **Missed calls** – one tap to call back or send an SMS; a notification for every missed call
- OTP shown in the notification with a **Copy OTP** button (hidden on the lock screen)
- **OTP tab**: OTP codes from SMS **and from other apps' notifications** (WhatsApp, Google, Amazon, bank apps…), big and with a Copy button. Needs notification access; OTPs stay on the phone for 24 hours only
- Big text, no internet permission, no ads, no tracking, no libraries
- Links in SMS are not clickable (protects from fraud links)
- **🛡 Power Shield**: fraud SMS are blocked automatically and never reach the inbox — fake e-challan, KYC / account-block, electricity disconnection, parcel, prize / reward points, tax refund, "money sent by mistake", fake bank SMS from phone numbers, job / loan offers, OTP requests, APK links. Kept 60 days in the Shield list ("Not fraud" restores). Can also scan old messages. Offline.
- **Directly linked to [UPI Voice](https://github.com/shivarghyadas-code/upi-voice)**: the moment a bank SMS is saved, UPI Voice is told and speaks the amount (needs UPI Voice v17+). Bank tab has buttons to open UPI Voice and its QR screen.
- **🗑 Clear** buttons: clear one chat, all messages, bank messages, or messages older than a month; clear the missed-calls list
- Works with **no internet**: SMS arrive over the mobile signal only (mobile data / Wi-Fi can be off)

**Download:** [Releases](../../releases/latest) → `Private-Messages.apk`

## Setup on the phone
1. Install the APK, open it, tap **Allow** for all permissions.
2. Tap **Set as main SMS app** and choose Private Messages.
3. MIUI: Settings → Apps → Manage apps → Private Messages → **Autostart ON**, **Battery saver: No restrictions**, notifications allowed.

To go back to the old SMS app: Settings → Apps → Default apps → Messaging.

Picture messages (MMS) are not shown.
