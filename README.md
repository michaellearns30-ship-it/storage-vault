# Storage Vault

A small Android app for Mike's phone. It gives Buffy (through MCP Vault) permission to save, read, list and delete files **only inside one folder Mike picks**. Images too: Buffy can save an image there, and Mike can open it later in the app.

**Download:** [storage-vault-v0.1.0.apk](https://github.com/michaellearns30-ship-it/storage-vault/releases/download/v0.1.0/storage-vault-v0.1.0.apk)

Version name 0.1.0, version code 1. Package `com.buffy.storagevault`. Target SDK 35, minimum Android 8.0 (API 26). Signed release APK. SHA-256 of the APK: `c303c4fe0cd73486071d65e817e0343feab2b649e484dc87da0af2cd83270426`.

## What it does

- Keeps a foreground listener on its own ntfy topic (default `bloodxcode-storage-9482`; replies on `bloodxcode-storage-9482-reply`).
- Runs JSON jobs for the vault server: `list`, `read` (text or base64 for binary), `write` (text or bytes), `save_image`, `delete`, `stat`, `info`.
- Works only inside the one folder picked with Android's folder picker (`ACTION_OPEN_DOCUMENT_TREE`) and keeps that permission. The app asks for **no storage permission**.
- Rejects any path that could leave the folder: leading `/`, `..`, `.`, empty parts, backslashes, colons, control characters, spaces at the ends of a part, too long or too deep paths.
- Shows the files in the folder. Tap an image to open it as a picture. Tap text to read it. Long-press a file to delete it.
- Posts results back to the reply topic. Small JSON fits in one ntfy message. Longer JSON or file bytes go as one ntfy attachment (raw bytes) with SHA-256. If the attachment upload fails, both sides fall back to base64 chunks with a job id, part number, part count and SHA-256.

## How Buffy calls it

MCP Vault is at `https://ai-code-pad-mcp.vercel.app/api/vault` (repo `michaellearns30-ship-it/ai-code-pad-mcp`). It has these extra tools; the existing vault tools are unchanged:

| Tool | Arguments | What it does |
| --- | --- | --- |
| `storage_list` | `{ path? }` | List files and folders in the vault folder (or a subfolder). |
| `storage_read` | `{ path, as? }` | Read text or base64 (`as`: `auto`, `text`, `base64`). |
| `storage_save` | `{ path, content, encoding? }` | Save or overwrite a text file, or base64 bytes. |
| `storage_save_image` | `{ path, base64, mime? }` | Save an image (base64 or a `data:image/...;base64,` URL). |
| `storage_delete` | `{ path }` | Delete one file. Folders are refused. |
| `storage_stat` | `{ path }` | Size, type, modified time and SHA-256. |
| `storage_info` | `{}` | Folder name, file count, total bytes, app version. |

Each call sends one job to the phone topic and waits up to about 22 seconds for the phone to answer. If the phone does not answer, the tool returns a clear timeout error.

### Job format (phone side)

Small job without file bytes:

```json
{"v":1,"id":"<uuid>","job":"list","path":"notes"}
```

Job with file bytes: inline `"enc":"inline","data":"<base64>","size":N,"sha256":"..."` when it fits in one message, otherwise `"enc":"attach"` with the raw bytes as the ntfy attachment and the job JSON as the message text, otherwise `"enc":"chunks"` with `chunk`, `chunks`, `size`, `sha256` and base64 `data` on each chunk.

Reply without file bytes: `{"v":1,"id":"...","kind":"reply","ok":true,"result":{...}}` or `"ok":false,"error":"...","code":"..."`. Larger replies use `kind:"reply-attach"` (JSON attachment), `kind:"reply-data"` (raw file attachment for `read`), or `kind:"reply-chunk"` / `kind:"reply-data-chunk"` for the chunk fallback.

### ntfy free limits (why attachments are the main route)

ntfy.sh free allows 4,096 bytes per message, 250 messages per day per visitor, 2 MB per attachment and 3 hours of attachment retention, with a burst of 60 requests. One job plus one reply usually costs 2–4 requests and 2–4 messages. Chunking a 100 KB file across messages would use about 40 messages by itself, so the bridge sends file bytes as one attachment and keeps chunking as the fallback. File limit is 1.9 MB per file.

### Server settings

`ai-code-pad-mcp` reads optional env vars: `STORAGE_TOPIC` (default `bloodxcode-storage-9482`), `STORAGE_REPLY_TOPIC` (default `<phone topic>-reply`), `STORAGE_NTFY_URL` (default `https://ntfy.sh`) and `STORAGE_WAIT_MS` (default `22000`). The topic names are not shown on the public vault page.

## Install on Mike's phone

1. Open the download link on the phone and install the APK. Allow install from the browser when Android asks.
2. Open **Storage Vault**.
3. Tap **Pick folder** and choose one folder (or make a new folder like `StorageVault` and pick it). Allow the folder prompt.
4. Allow **notifications** when Android asks (or tap the button in Phone settings).
5. Tap **Allow battery unrestricted** and allow it. On OxygenOS also open Settings > Apps > Storage Vault > Battery and pick **Unrestricted**; turn on **Auto-launch** if your phone shows it.
6. The Listener card should say **On — Listening for Buffy jobs**. The notification also says "Listening for Buffy jobs".
7. Wait a few seconds. Ask Buffy to run `storage_info`. It should show your folder name and file count.
8. Ask Buffy to run `storage_save` with a short text file, then `storage_save_image` with an image. Both show under **Files in your vault**. Tap the image to open it.

The app restarts the listener by itself after a phone reboot or an app update when the listener is on.

## Phone settings that matter

- **Notifications:** allow them. Android 13 and later asks the first time.
- **Battery:** unrestricted. This keeps the foreground listener alive when the screen is off.
- **Auto-launch** (OxygenOS): turn it on if present.
- **Folder permission:** if Android ever asks you to pick the folder again, pick the same folder. The app says "Folder permission lost" when that happens.

## Other routes (not built now)

The same phone folder can be used in simpler ways later if Mike wants:

- **Route 1 — Tasker.** Tasker already catches notifications from the vault ntfy topic (`%evtprm3`). Later a Tasker task can write a text file into a folder Tasker is allowed to use and post a reply message back. Images and other folders are harder in Tasker.
- **Route 2 — Termux.** Termux can run a small script on the same folder with `termux-setup-storage` (shared folders like Download and Documents). Free, no root, but it is a terminal app.

No Tasker task or Termux script is built in this version.

## Security

- The main rule is the folder boundary. The app has no storage permission; it uses only the folder picker grant for the one picked folder.
- Every job path goes through `PathSafety.normalize()` first (leading `/`, `..`, `.`, empty parts, backslash, colon, control characters, long parts, deep paths are rejected).
- The app then walks the path part by part from the picked folder's document id using `DocumentsContract` child queries. It never builds a filesystem path, so a path cannot walk out of the picked folder.
- `delete` refuses folders. Reads and writes are capped at 1.9 MB.
- Only `https://ntfy.sh` links are downloaded for job attachments; download links from anywhere else are refused.
- No accounts, ads, analytics or third-party libraries. The app talks only to `ntfy.sh`.

## Build

No Gradle. The build uses JDK 17, Android SDK build-tools 35.0.0, platform android-35, and `zip`.

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
bash build.sh
```

The script writes `dist/storage-vault-v0.1.0.apk`. Without signing files it writes an unsigned APK for a compile check. Signing files (`storage-vault-release.jks` and `keystore.properties` with `storePassword`, `keyPassword`, `keyAlias`) live in the private repo `michaellearns30-ship-it/storage-vault-signing`, not in this repo. Put them in `signing/` or point `VAULT_SIGNING_DIR` at them.

Run the core tests (path safety, chunking, chunk assembly):

```bash
JAVA_HOME=/path/to/jdk17 bash tests/run-tests.sh
```

## Tests

- 182 core Java tests pass: path safety (good paths, escapes, control characters, limits), SHA-256 known vectors, base64 chunk split and join for several sizes, chunk message sizes under 4,000 bytes, reply chunks joining back to the full reply, chunk assembly in any order, duplicate parts, bad checksum, bad size, missing parts, bad part number.
- Server tools tested locally (51 checks pass): the real `api/vault.js` handlers against a fake phone over a local ntfy-compatible relay. Covers tools/list (old tools kept, new tools added), existing vault tools, save/read small text, save/read large text, save image with data URL, read image as base64, stat, list, delete, delete refusal for folders, path escapes (`../`, `/etc/passwd`, `a/../../`, `//`, `/./`, backslash, colon, NUL), files over 1.9 MB, chunk fallback in both directions and the clear timeout message.
- Real ntfy.sh: the slim server suite passed 35 of 35 checks over real ntfy.sh topics (small text, image save, image read, stat, list, path rejection, delete, clear timeout, existing vault tools).
- Live deployed vault: the Vercel `/api/vault` has all storage tools plus the existing tools, and a fake phone on the default topics passed info, save text, save image, read text, read image base64, list, stat with matching SHA-256, escape rejection and delete. `vault.html` stays 200 and has no storage topic name.
- Not tested: a real phone. The app was compiled and signed here, but not installed on a phone. Android folder picker behavior on the OnePlus 12, battery behavior and the real listener must be checked on the phone.

## Privacy and limits

- No storage permission. Files stay in the picked folder.
- Topic names are the shared secret for the phone bridge. Anyone who knows a topic can send jobs to it or read replies while they are cached (12 hours). Do not post topic names in public. Change both sides together under **Connection** and in the server env vars if they leak.
- ntfy.sh free has a daily message limit (250 per visitor) and request limits. Busy days can get "ntfy rate limit reached"; wait about a minute and try again.
- Files over 1.9 MB cannot move through ntfy. Attachments expire on ntfy after 3 hours, so the phone and the server must be online at the same time.
- The real phone must have network access for any tool call.

## License

MIT. See [LICENSE](LICENSE).
