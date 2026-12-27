<div align="center">

# 📱 XCT Git Manager

**Manage GitHub from your phone — publish large XCT Patch packages directly to GitHub Releases.**

![Android](https://img.shields.io/badge/Android-3DDC84?style=flat-square&logo=android&logoColor=white)
![Java](https://img.shields.io/badge/Java-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![GitHub](https://img.shields.io/badge/GitHub-181717?style=flat-square&logo=github&logoColor=white)
[![Telegram](https://img.shields.io/badge/Telegram-XCT%20Team-26A5E4?style=flat-square&logo=telegram&logoColor=white)](https://t.me/XcT_v_TeaM)

</div>

---

**Manage GitHub from your phone. Publish large XCT Patch packages directly to
private GitHub Releases — without a computer, without the GitHub website, and
without sending the file through a small VPS.**

XCT Git Manager is a lightweight Android app built for the XCT workflow. It
combines everyday repository management with a dedicated release-asset
uploader for large patch resources.

## Highlights

- **Direct Release asset upload** — send one file of up to **500 MB** straight
  from your phone to a GitHub Release.
- **Built for XCT Patch** — defaults to the private
  `zikoBoss/xct-patch-resources` storage repository and returns the direct
  asset link the XCT Patch bot can register.
- **No VPS in the middle** — large packages travel phone → GitHub, so a small
  server never carries, stores, or hashes the whole file.
- **Progress and integrity** — live upload progress, cancellation, and
  SHA-256 calculated while the file streams.
- **One-tap handoff** — copy the direct link, copy `github:<asset_id>`, or
  share the link immediately after upload.
- **Whole-project publishing** — upload a complete project folder in one
  commit while unchanged files are skipped.
- **Repository management** — browse public and private repositories, create
  repositories and branches, and manage visibility.
- **Token protection** — your GitHub token is encrypted with the Android
  Keystore and is never included in this repository.

## Release asset workflow

1. Open **ACCOUNT** and connect with a fine-grained GitHub token limited to
   the private storage repository:
   - **Contents: Read and write**
   - **Metadata: Read**
2. Open **RELEASE**.
3. Keep the default storage repository or enter another `owner/repository`.
4. Choose the large package.
5. Confirm or edit the suggested release tag.
6. Tap **Upload directly to GitHub**.
7. Copy the direct link and send it to the XCT Patch bot when it asks for the
   resource source.

The bot reads the asset size and SHA-256 digest from GitHub and registers the
resource. App users then download it in chunks directly from GitHub after
`patch.xct.codes` authorizes their session.

## Project upload

The **UPLOAD** tab publishes a whole project folder to a selected repository
and branch in one commit. Smart ignore rules can skip build output,
dependencies, and sensitive files.

## Download

Installable APKs are published on the
[GitHub Releases page](https://github.com/zikoBoss/XCT-Git-Manager/releases).
Download the latest `XCT-Git-Manager-*.apk` and install it on Android.

## Build from source

GitHub Actions builds the APK on pushes to `main`, on version tags, and on
manual workflow runs. A version tag such as `v2.1.0` also publishes the APK
to GitHub Releases automatically.

## Security notes

- Keep the XCT Patch storage repository **private**.
- Prefer a fine-grained token limited to that one repository.
- Never share your token or commit it to a repository.
- The public source code contains no token, password, or private key.
