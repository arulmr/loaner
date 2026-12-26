# Firebase account sync

## Configure your project

1. Create a Firebase project owned by you. Register an Android app with package `com.arulm.loaner`.
2. Download `google-services.json` from Firebase and place it in `app/google-services.json`. Both root and nested copies of this filename are ignored by Git. Never add a service-account private key to the Android app or repository.
3. Enable **Authentication → Email/Password**. In **Authentication → Users → Add user**, create the email/password account you will use on your devices. Configure password policy and email templates as desired. The Android app offers sign-in only; it never creates accounts.
4. Create a **Cloud Firestore** database in production mode. Select a region suitable for your family before creation.
5. In **Authentication → Users**, open your account and copy its **User UID** (not its email). Open `firestore.rules`, find `approvedUser()`, and enter that UID in its allowlist:

   ```javascript
   function approvedUser() {
     return request.auth != null && request.auth.uid in [
       'PASTE_YOUR_FIREBASE_USER_UID_HERE'
     ];
   }
   ```

   Additional quoted UIDs can be separated by commas. The checked-in list starts empty and denies all sync until configured. Approved accounts still cannot access each other's workspaces; use the same account on your devices to share data. Keep the ownership check and validation rules unchanged.

6. Deploy the rules after editing the allowlist:

   ```powershell
   pnpm install
   pnpm exec firebase login
   pnpm exec firebase deploy --only firestore:rules --project YOUR_PROJECT_ID
   ```

   Alternatively, paste the complete updated `firestore.rules` into **Firestore Database → Rules** and click **Publish**. An edit on your computer alone does not change server permissions. Deploy/publish again whenever you add or remove a UID. Removing approval blocks future cloud access but does not erase data already cached on a device.

7. Build with `./gradlew test assembleRelease`. Keep the existing release signing key for updates.

The Google Services plugin applies only when `app/google-services.json` exists. Without it, the app builds and works locally; Settings reports that cloud sync is unavailable. Do not publish a cloud-enabled release until the real configuration and rules are installed and tested on your project. Version 3.0 is prepared for this feature; no live project is configured by this change alone.

## Using sync

- Create your account in Firebase Console, then open **Settings → Account & sync** to sign in or request a password reset. Account creation is not exposed or called by the Android app.
- Sync status appears on the dashboard and in Settings, with the last successful server-sync time. The compact **Accounts & sync** card shows status, last sync, **Sync now**, and **Sign out** (or **Sign in** when signed out). Pending local changes, connection issues, and conflicts are displayed explicitly. Migration and recovery actions are under **Data → Account data tools**.
- Devices using the same account synchronize the same lenders, loans, closures, and renewal history. Different accounts are isolated. There is no family invitation/role system in this version.
- Original local-only data is kept separately. After sign-in, account data is shown. To migrate the original data, explicitly choose **Import original local loans into account** and confirm. This replaces the account dataset; export both datasets first if you want to retain both. Automatic merging is not performed.
- Sign-out returns to the original local-only data. Account caches and unsynced changes remain private on the device and are loaded when that account signs in again.
- Edits are saved locally first and uploaded while the app is open. A server listener receives other-device changes. Offline edits survive restarts. Use **Retry sync** after a failure or reconnect. This implementation does not run background synchronization after the app exits.
- Conflicting edits stop uploads and show **Use cloud copy** or **Use this device's copy**. Both choices require confirmation. The discarded copy is retained in an account-specific local recovery file; **Restore last conflict recovery copy** restores it as the current dataset. Export the current dataset before restoring. Only the most recent recovery copy is retained.
- JSON import and loan deletion synchronize as account dataset changes. PIN hashes, biometrics, passwords, and appearance settings are never included in the cloud payload or JSON exports.

## Storage and security model

Sync additionally requires explicit UID approval in `approvedUser()` in `firestore.rules`. Being signed in or owning a document path alone does not grant access. This allowlist controls Firestore access; it does not itself prevent Firebase Authentication sign-in or registration through other clients.

Data is stored in `/users/{uid}/loaner/workspace` as a JSON string with a monotonic revision and server timestamp. One atomic document keeps lender references and renewal/closure history consistent. A transaction compares the previously read revision before replacing the document. This prevents silent whole-dataset overwrites across devices, at the cost of requiring conflict resolution even for edits to different loans.

The app limits the UTF-8 JSON payload to 800 KB, below Firestore's document limit. If exceeded, changes remain on the phone and an export/reduction is required before sync can continue. Large portfolios should migrate to record-level collections in a later schema.

Rules require an authenticated matching UID, reject unexpected fields and invalid revision transitions, require a server timestamp, and deny document deletion. Firebase project administrators still have access through administrative tools. This is **not end-to-end encryption**. Local account caches are app-private JSON; the PIN is an app lock, not database encryption. Android automatic app backup is disabled for this build to avoid backing up account caches and Firebase sessions through that mechanism. Explicit JSON export remains available.

## Local verification

Rules tests use a demo project and never touch production:

```powershell
pnpm install
pnpm run test:rules
./gradlew test
```

For Android emulator integration, use a temporary Firebase Android configuration targeting `demo-loaner` in the ignored `app/google-services.json`, then:

```powershell
pnpm exec firebase emulators:start --only auth,firestore --project demo-loaner
./gradlew assembleDebug -PfirebaseEmulators=true
```

Debug builds with that property use application ID `com.arulm.loaner.emulator` (include a matching Android client in the demo config) and connect to the host emulator at `10.0.2.2:9099` and `10.0.2.2:8080`. Release builds always ignore the emulator property. Local HTTP is enabled only in the debug manifest. Remove the temporary demo configuration and use your actual configuration for a production build.

Before publishing, verify two-device create/edit/delete/renewal, offline edits, concurrent conflicts, password reset, account switching, and that one UID cannot access another UID's data. Unit tests and rules tests do not substitute for this production-project check.

Firebase references: [Android setup](https://firebase.google.com/docs/android/setup), [email/password authentication](https://firebase.google.com/docs/auth/android/password-auth), [transactions](https://firebase.google.com/docs/firestore/manage-data/transactions), [access rules](https://firebase.google.com/docs/firestore/security/rules-conditions).
