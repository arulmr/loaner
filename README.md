# Loaner

Loaner is a private, offline-first Android app for tracking gold loans and personal loans in separate profiles.

## Features

- Bank and pawn-shop lender management
- Separate Personal Loans profile with reducing-balance EMI schedules, fees, insurance, optional GST, foreclosure, and as-of-date summaries
- Active, inactive, and closed personal-loan views with sorting and selected-column XLSX export
- Per-device gold and personal sync switches; personal-loan data uses a separate Firestore document and encrypted local cache
- Personal-loan backups are encrypted with the profile key; gold-loan backups retain their original JSON format
- Per-lender month-based or day-based interest calculation
- Loan holder autocomplete and lender-aware loan entry
- Principal, monthly/yearly interest, accrued interest, total, and elapsed-period calculations
- Bank due dates with 30-day orange and 7-day red warnings
- Loan filtering and sorting
- Closure amounts and renewal-cycle history
- Permanent loan deletion with confirmation
- Dashboard totals for active and closed loans
- Optional local 4-digit PIN with an in-app keypad
- Optional biometric unlock after a PIN is configured
- Light and dark appearance modes
- Complete JSON backup/import (the PIN is deliberately excluded)
- In-app GitHub Releases update download and Android installer handoff
- Update handoff survives Android process recreation and supports OEM installer fallbacks
- Install-source permission uses request-code-free lifecycle resumption for FragmentActivity compatibility

Day-based interest uses completed calendar months plus the remaining days. Month-based interest rounds any partial calendar month up to the next full month. Bank due dates are one year after the loan date, minus one day.

## Build

Requirements: Android SDK 36 and JDK 17 or newer supported by your Gradle version.

```powershell
./gradlew test assembleDebug
```

For a signed release, create `keystore.properties` at the project root (it is ignored by Git):

```properties
storeFile=loaner-release.jks
storePassword=your-password
keyAlias=loaner
keyPassword=your-password
```

Then run `./gradlew test assembleRelease`. Keep the keystore safe: Android updates must be signed with the same key.

## Privacy

Firebase email/password account sync is available when configured. See [FIREBASE_SETUP.md](FIREBASE_SETUP.md) for project setup, migration, conflict recovery, rules, tests, and the storage/security model. `google-services.json` is deliberately excluded from Git.

Personal Loans requires a key of at least eight characters each time the app starts. The key is never stored, exported, or sent to Firebase. Personal-loan local data, backups, and the Firestore payload are encrypted with AES-GCM using a PBKDF2-derived key. Use the same key on devices that sync the personal profile. There is no password recovery for this key; keep it safe. The key used to unlock the separate web app is not imported automatically.

Local-only loans remain on the device unless exported or explicitly imported into a signed-in account. Account loans are sent to your configured Firestore project. The optional PIN hash is stored separately and is never included in sync or backups.

