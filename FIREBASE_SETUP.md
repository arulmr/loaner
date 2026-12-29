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

### Personal Loans in v4.0

1. Open Personal Loans with the profile switch and enter a new key of at least eight characters, or the same key already used on another device. The app asks for it after each fresh launch.
2. In Settings, sign in to your existing Firebase account and turn on **Sync personal loans on this device**. Leave that switch off on a gold-only device. You can turn gold sync off independently on a personal-only device.
3. If this device already has local personal loans, choose **Import original local personal loans** to replace the account's personal dataset. The original local copy remains separate.
4. On another device, sign in with the same Firebase account, enable personal sync, and unlock with the same personal key. Each profile shows its own status, last sync, and conflict choices.

Personal backup exports are encrypted JSON. The selected-column XLSX export is an unencrypted spreadsheet intended for manual use. Neither export contains the PIN. The personal key is not stored or recoverable; keep it somewhere safe outside the app.

## Storage and security model

Sync additionally requires explicit UID approval in `approvedUser()` in `firestore.rules`. Being signed in or owning a document path alone does not grant access. This allowlist controls Firestore access; it does not itself prevent Firebase Authentication sign-in or registration through other clients.

Gold data remains in `/users/{uid}/loaner/workspace`. Personal loans use `/users/{uid}/loaner/personalWorkspace`. Each has its own revision, cache, listener, conflict resolution, status, and per-device sync switch. Gold sync starts enabled to preserve existing behavior; personal sync starts disabled. Sign in once, then enable only the profiles that device should sync. A gold-only device does not read the personal document. Switching a profile's sync off returns its original local-only data without deleting its encrypted account cache.

The personal payload is encrypted with a profile key entered on each device. Neither that key nor the app PIN is in Firestore. The personal local store, account cache, recovery copy, and exported backup are also encrypted. A new device needs the same profile key to decrypt its synced data. Gold sync and gold backups retain their existing storage and security behavior.

Each document has a JSON string payload with a monotonic revision and server timestamp. A transaction compares the previously read revision before replacing a document. This prevents silent whole-dataset overwrites across devices, at the cost of requiring conflict resolution even for edits to different loans within one profile.

**v4.0 rules update:** The checked-in `firestore.rules` now permits both document names for approved UIDs. Because its UID list is intentionally empty, copy your UID from your currently published rules into `approvedUser()` before deploying this file, or add the `personalWorkspace` path to the rules in Firebase Console. Never deploy the checked-in empty allowlist unchanged; it would block existing gold sync.

If Personal Loans shows `PERMISSION_DENIED`, the production project is still running rules that only match `/users/{uid}/loaner/workspace`. Publish the updated rule with `match /users/{userId}/loaner/{workspaceId}` and keep `workspaceId in ['workspace', 'personalWorkspace']` in `owner()`. Preserve your existing approved UID list. No UID or private configuration belongs in the public repository.

The app limits the UTF-8 JSON payload to 800 KB, below Firestore's document limit. If exceeded, changes remain on the phone and an export/reduction is required before sync can continue. Large portfolios should migrate to record-level collections in a later schema.

Rules require an authenticated matching UID, reject unexpected fields and invalid revision transitions, require a server timestamp, and deny document deletion. Firebase project administrators can read gold-loan data through administrative tools; gold sync is **not end-to-end encrypted**. The personal-loan payload is encrypted before upload, so an administrator sees its ciphertext and metadata but not its loan details without the personal key. Gold account caches remain app-private JSON; personal caches are encrypted. The PIN is an app lock, not gold-database encryption. Android automatic app backup is disabled to avoid backing up account caches and Firebase sessions through that mechanism. Explicit profile-specific export remains available.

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
