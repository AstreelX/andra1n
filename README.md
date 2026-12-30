<!-- Sponsor Banner -->
# Sponsors

<p align="center">
  <a href="https://astnetx.com/en/" target="_blank" rel="noopener noreferrer">
    <img width="1080" height="480" alt="Sponsored by astnetx.com" src="https://github.com/user-attachments/assets/842aae94-4ff3-49d7-bb63-8756ca004d29" />
  </a>
</p>

---

<p align="right">
  <strong>English</strong> | <a href="README.ru.md">Русский</a>
</p>

# andra1n

![Platform](https://img.shields.io/badge/platform-Android%207.0%2B-green)
![Architecture](https://img.shields.io/badge/arch-arm64--v8a-blue)
![Min SDK](https://img.shields.io/badge/min%20SDK-24-informational)
![Status](https://img.shields.io/badge/OPEN_BETA-orange)

![License](https://img.shields.io/badge/license-GPLv3-blue)
![Release](https://img.shields.io/github/v/release/AstreelX/andra1n)
![Downloads](https://img.shields.io/github/downloads/AstreelX/andra1n/total)

A minimalistic Android app for running `arm64` bootrom exploit and jailbreak utilities over USB OTG on rooted Android devices.

> **Unofficial.** Not affiliated with the `checkra1n`, `palera1n`, `gaster`, `a6meowing` or `primepwn` teams. Apple, iPhone, iPad and iPod are trademarks of Apple Inc.
>
> Not to be confused with the older, abandoned `wynwxst/andra1n` Termux/proot script.

> [!WARNING]
> **Use at your own risk.** This app executes low-level bootrom exploits and jailbreak binaries with **root** privileges and interacts directly with USB device nodes (`/dev/bus/usb`). Jailbreaking and running root-level operations can cause bootloops, getting stuck in DFU/Recovery, or data loss on either device. The author is not responsible for any damage to your devices or data. Back up your Apple device before proceeding.

> [!CAUTION]
> - **Before you start — check the buttons.** DFU entry and DFU exit both depend on the **Power** and **Home** buttons. If one of them is broken or unreliable on the target device, do not start: getting it out of DFU afterwards is exactly where a half-dead button becomes a problem.
> - **A10/A11: the passcode, Face ID and Touch ID must be disabled first.** They do not work while jailbroken and come back only after booting stock. On iOS 15 the passcode must be off for as long as the device is jailbroken; on iOS 16 it must be off **since a restore**, and *Reset All Contents and Settings* counts as a restore.
> - **Rootful `palera1n` writes a FakeFS to the device** (5–10 GB, up to 10 minutes to set up). Removing it requires `--force-revert -f`, otherwise the jailbreak leaves traces. **Known issue:** in some cases `--force-revert -f` removes the jailbreak itself while the FakeFS volume (~5–10 GB) remains on the device; we are investigating and will fix this if it turns out to be on `andra1n`'s side.
> - This is an **open beta**. Expect breakage, and read the log before filing a report.

---

## ⬇️ Download

[**Download the latest APK**](https://github.com/AstreelX/andra1n/releases/latest) — requires Android 7.0+ (`arm64-v8a`) and root.

## 💖 Support

`andra1n` is a free, open-source project maintained in spare time. If it saved your device or you just want to support development, you can use any of the links below. Donations are optional and do not unlock any features.

- [**CloudTips**](https://pay.cloudtips.ru/p/93d40446) — for Russian users
- TRX(Tron)/USDT/USDC
`TSZqPgbjPXy6rzYovyu4UQG3TkW93Vpy3U`
- ETH/USDT/USDC
`0x0521afa40d8e53b04f6c12e02fcf24103f19fbcf`
- SOL/USDT
`3QzJLsKbvEFuKPvdSasq7CDdMfNLegwi5YvuVCVeRSqb`
- BTC
`bc1qkeg8sm0er4n5curqk89wv8qlxragg3th8m2tpj`
- TON
`UQDrZIUJLivinFaG3YNGkvWtDersVGXHj-AecyiBEis4jL2I`

> [!NOTE]
> Donations go to the `andra1n` developers, not to the upstream exploit tools (which are downloaded or imported separately).

<details>
<summary>📸 Screenshots</summary>

<!-- Upload screenshots via GitHub's drag-and-drop into any issue/PR (produces a user-attachments URL), or use an external host like Imgur. Do not commit large images to the repo. -->
<!-- ![Main screen](URL) -->
<!-- ![DFU timer](URL) -->

</details>

---

## 🛠️ Supported Tools

`andra1n` includes a built-in binary manager (**Select**) with one-tap downloads for supported presets (long-press a preset to re-download) as well as local file import (`.elf` or `.zip`).

| Tool | Purpose | Target Chips (CPID) / OS | Built-in Preset | Version | Flags / Modes |
| :--- | :--- | :--- | :---: | :---: | :--- |
| **checkra1n** | Jailbreak | Apple A7–A11 · A8–A11: up to iOS 14.8.1 · A7: up to iOS 12.5.7 (device limit) · **15+ not supported** | Yes | 0.12.4 | `-c` (CLI mode, required), `-v`, `-V`, `-s`, `--force-revert` |
| **palera1n** | Jailbreak | A9–A11 iPhones · iPad mini 4, iPad Air 2, A9/A9X/A10/A10X iPads · iPod touch 7 · iOS/iPadOS 15.0 – 26.x, up to the device's own maximum | Yes | v2.4 | `-l` (Rootless, used by default), `-f` (FakeFS / rootful), `-c` (Create FakeFS, only together with `-f`), `-B` (partial FakeFS, required on 16 GB devices), `-s`, `-v`, `-V`, `--force-revert` |
| **gaster** | pwned DFU | Apple A7–A11 (S5L8960, S5L7000–7002, S5L8000–8004, S5L8010–8015) | Yes | fork | `pwn` (default), `reset` |
| **a6barking** | pwned DFU | Apple A6 / A6X (S5L8950, S5L8955) | Yes | fork | No flags used |
| **primepwn** | pwned DFU (`limera1n` / `steaks4uce` / `SHAtter`) | S5L8720, S5L8920, S5L8922, S5L8930 | Yes | fork | No flags used |

**Not supported:** A5/A5X, A12 and newer (iPhone XS/XR/11 and later), T2. `primepwn`'s own A12/A13 exploit is not implemented in it, and the app does not use its image-booting mode.

> [!NOTE]
> All pwn utilities (`gaster`, `a6barking`, `primepwn`) are used strictly for pwned DFU entry. On A3/A4 the chain ends there: the jailbreak itself has to be loaded separately.

---

## ✨ Features

- **Built-in binary downloader & validator:** One-tap preset downloads and local `.elf` / `.zip` import, with `ELF64` (`aarch64`) validation and rejection of unsupported `.AppImage` and wrong-ABI files. Every preset is a **pinned** build, verified against a SHA-256 list shipped with the app.
- **Why pinned builds:** Android Bionic and static `musl` binaries work. Desktop Linux `glibc` builds do not run on Android at all (the kernel returns `ENOENT` because `/lib/ld-linux-aarch64.so.1` does not exist), so the validator inspects `PT_INTERP` and rejects them on import, and presets are pinned to verified builds.
- **Smart Apple USB detection & chip-aware selection (`UsbManager` + `sysfs`):** Detects **Normal**, **Recovery**, **DFU**, **pwnDFU** (`PWND:[...]`), **PongoOS** (`0x4141` / `0x1338`), and **WTF** (`0x1222`) modes, reads `CPID` to identify the Apple chip, auto-selects or prompts for compatible tools while disabling incompatible presets, and picks the matching DFU button profile (**up to A9**, **A10**, or **A11**).
- **Android USB workarounds (tool error `-76` & autosuspend):** Pre-creates `/dev/bus/usb/BBB/DDD` character device nodes itself (`mknod c 189 <minor>`, where `minor = (bus - 1) × 128 + (dev - 1)`) before launch and during USB reconnects so tools do not fail racing Android `ueventd`, runs a USB binder helper for `a6barking`, disables USB autosuspend before execution, and cleans up unused nodes afterward.
- **Built-in DFU timer & auto-launch:** Step-by-step DFU helper with automatic launch when DFU is detected. For `gaster`, `a6barking`, and `primepwn`, waits for DFU if not yet connected and skips execution if the device is already in `pwnDFU`.
- **Automatic recovery & watchdogs:** Prepares `/tmp` and `TMPDIR=/data/local/tmp` for `palera1n`, handles PongoOS `libusb` disconnects/stalls, auto-exits Recovery (`palera1n -n`) if the device lands in Recovery after a rootful `palera1n` attempt, verifies post-`PATCH` `pwnDFU` state, and auto-retries `gaster` on stalls. Auto-stops on boot completion and performs a soft USB reset (`authorized 0 -> 1`) on forced stop in DFU.
- **Diagnostic logs & crash recovery:** Colorized terminal with ANSI support and font size controls (`-` / `+`). Saves full session logs to `Download/andra1n/andra1n_YYYYMMDD_HHmmss.txt` (Android 10+) or `Android/data/net.astreel.andra1n/files/logs/` (older), and recovers the session log on next launch after an unexpected crash. Copy or clear logs via the toolbar icons, or share the log file (with an appended system USB dump) by long-pressing the `andra1n` title. The log already contains host SoC, kernel version, ROM, app version, CPID and the flags used.
- **Bilingual UI & onboarding:** Built-in English / Russian switcher (`EN` / `RU`) and a first-launch onboarding flow covering language selection, risk disclaimer, and compatibility guidelines.
- **No telemetry.** The app talks to the network only to fetch presets and check GitHub Releases for app updates.

---

## 📋 Requirements

- **Android device:**
  - Android 7.0+ (API 24+)
  - `arm64-v8a` (64-bit ARM) architecture
  - **Root access** (Magisk / KernelSU / APatch)
  - USB OTG support
  - Screen unlocked, app in the **foreground**, battery optimization **disabled** for the app
- **Cables / Adapter:**
  - **USB OTG adapter** (e.g., USB-C to USB-A OTG adapter + USB-A to Lightning / 30-pin cable).
  - Direct **USB-C to Lightning** cables **do not work at all** (`ret -110`, USB control transfer timeout). `palera1n` documents the same class of problem: "Official Apple USB-C cables as well as some other USB-C cables cannot be used to enter DFU mode", because of differing accessory IDs. Use USB-A to Lightning via an OTG adapter.
  - A hub generally works, but a cheap passive hub can drop the link on the first re-enumeration. Prefer a direct connection.
  - Some ROMs (MIUI/HyperOS, some One UI builds) disable OTG by themselves — check that it is on and stays on.
- **Apple device:** DFU mode (entered manually), working Power/Home buttons, and on A10/A11 the passcode / biometrics disabled.
- **Binary:**
  - Download directly inside the app via **Select ARM64** (see **How to Use** below), or import your own static `arm64` Linux (`musl`) / Android Bionic ELF binary.

---

## 🚀 How to Use

1. **Install the app:** Download the APK from [GitHub Releases](https://github.com/AstreelX/andra1n/releases) and install it on your rooted Android device.
2. **Complete onboarding & grant root:** Select your language, review the warning, and allow superuser permissions when prompted (`ROOT: Magisk` / `KernelSU` / `APatch` / `ROOT: OK` badge in the top bar).
3. **Select or download a binary:** Tap **Select**, then tap a built-in preset (`checkra1n`, `palera1n`, `gaster`, `a6barking`, `primepwn`) to download and activate it, or choose a local `arm64` ELF / ZIP file. Long-press a preset to force a re-download.
4. **Configure flags (optional):** Choose any desired options for the active tool — see the **Flags / Modes** column in **Supported Tools** above. On A10/A11 disable the passcode first. On 16 GB devices use `-B` instead of `-c`.
5. **Connect your Apple device:** Connect it to your Android device via a **USB OTG adapter**.
6. **Start:**
   - If your device is already in **DFU Mode** (or **PongoOS** for `checkra1n`/`palera1n`), tap **START**.
   - If your device is in **Normal** or **Recovery Mode**, verify the DFU chip profile (**up to A9**, **A10**, or **A11**, auto-detected when `CPID` is available), tap **START**, and follow the on-screen DFU countdown. The tool will launch automatically as soon as DFU Mode is detected.
7. **Wait for completion:** Wait until the device enters `pwnDFU` or finishes booting. Keep the app in the foreground and the screen on. If something goes wrong, grab the diagnostic log via **Copy** or by **long-pressing the `andra1n` title**.
8. **Second device:** `checkra1n` only handles one device per launch (upstream known issue) — restart the run, don't retry in the same session.

---

## 📱 Supported Devices

Covers `S5L8720` through A11, depending on the selected tool (`primepwn` for `S5L8720`–A4, `a6barking` for A6/A6X, `gaster` for A7–A11, `checkra1n` for A7–A11, `palera1n` for A9–A11 plus iPad mini 4 and iPad Air 2). Anything outside the tables is untested.

`S5L8720` is the iPod touch 2G SoC (predates A-series naming). CPIDs differ between variants and even units of the same model (both tested iPhone 6s report `0x8003`, shared with 6s Plus and SE 2016), so the app reads the live CPID instead of trusting the model name.

**`palera1n` needs iOS 15+.** Every device that caps out on iOS 12 — iPhone 6/6 Plus, iPod touch 6, iPad Air, iPad mini 2/3 — is therefore `checkra1n`-only.

---

## ✅ Compatibility

Compatibility strongly depends on the Android host's USB stack, kernel version, root solution, OTG adapter/cable quality, and the target Apple device. Not every combination has been tested — the tables below show what has been confirmed working so far.

### Example setup

| Component | Configuration |
| :--- | :--- |
| **Android host** | Xiaomi 12X (Snapdragon 870), Android 13, Magisk · Poco M3 Pro (MediaTek Dimensity 700), Android 16, Magisk |
| **Connection** | USB OTG adapter + USB-A to Lightning cable |
| **Apple device** | iPhone 6s, iOS 14.7.1 |
| **Binary** | `checkra1n` (Linux `arm64`) |

### Tested devices

**Legend:**
- ✅ — works
- ⚠️ — works but flaky, or only on some hosts
- ❌ — fails, or not supported by this tool (chip or OS)
- — — supported by the tool, but this host/device combination is untested
- **(i)** — not tested on that exact device; inferred from the chip being supported by the tool

<details>
<summary><b>Snapdragon hosts</b></summary>
<br>

| Chip (CPID) | Devices | primepwn | a6barking | gaster | checkra1n | palera1n |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: |
| **S5L8920** | iPhone 3GS | ✅ | ❌ | ❌ | ❌ | ❌ |
| **S5L8720 / S5L8922** | iPod touch 2, iPod touch 3 | ✅ (i) | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPad 1 | ✅ (i) | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPhone 4, iPod touch 4 | ✅ | ❌ | ❌ | ❌ | ❌ |
| **S5L8950** | iPhone 5, 5c | ❌ | ✅ | ❌ | ❌ | ❌ |
| **S5L8955** | iPad 4 | ❌ | ✅ (i) | ❌ | ❌ | ❌ |
| **S5L8960** | iPhone 5s | ❌ | ❌ | ✅ | ✅ | ❌ |
| **S5L8960** | iPad Air, iPad mini 2 | ❌ | ❌ | ✅ (i) | ✅ (i) | ❌ |
| **S5L7000** | iPhone 6 | ❌ | ❌ | ✅ | ❌ (6) | ❌ |
| **S5L7002** | iPhone 6 Plus | ❌ | ❌ | ✅ (i) | ✅ (i) | ❌ |
| **S5L7002** | iPod touch 6 | ❌ | ❌ | ✅ (i) | ✅ (i) | ❌ |
| **S5L7002** | iPad mini 4 | ❌ | ❌ | ✅ (i) | ✅ (i) | ✅ (i) |
| **S5L7001** | iPad Air 2 | ❌ | ❌ | ✅ (i) | ✅ (i) | ✅ (i) |
| **S5L8000 / S5L8003** | iPhone 6s, 6s Plus | ❌ | ❌ | ✅ | ✅ | ✅ |
| **S5L8003** | iPhone SE (2016) | ❌ | ❌ | ✅ (i) | ✅ (i) | ✅ (i) |
| **S5L8002 / S5L8004** | iPad 5, iPad 6 | ❌ | ❌ | ✅ (i) | ✅ (i) | ✅ (i) |
| **S5L8001** | iPad Pro (A9X) | ❌ | ❌ | ✅ (i) | ✅ (i) | ✅ (i) |
| **S5L8010** | iPhone 7, 7 Plus | ❌ | ❌ | ✅ | ✅ (i) | ✅ (i) |
| **S5L8010** | iPod touch 7 | ❌ | ❌ | ✅ (i) | ✅ (i) | ✅ (i) |
| **S5L8011** | iPad Pro (A10X) | ❌ | ❌ | ✅ (i) | ✅ (i) | ✅ (i) |
| **S5L8015 / S5L8012** | iPhone 8, 8 Plus, iPhone X | ❌ | ❌ | ✅ | ✅ (i) | ✅ (i) |

</details>

<details>
<summary><b>MediaTek hosts</b></summary>
<br>

| Chip (CPID) | Devices | primepwn | a6barking | gaster | checkra1n | palera1n |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: |
| **S5L8920** | iPhone 3GS | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8720 / S5L8922** | iPod touch 2, iPod touch 3 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPad 1 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPhone 4, iPod touch 4 | ✅ | ❌ | ❌ | ❌ | ❌ |
| **S5L8950** | iPhone 5, 5c | ❌ | ✅ | ❌ | ❌ | ❌ |
| **S5L8955** | iPad 4 | ❌ | ✅ (i) | ❌ | ❌ | ❌ |
| **S5L8960** | iPhone 5s | ❌ | ❌ | ❌ | ❌ | ❌ |
| **S5L8960** | iPad Air, iPad mini 2 | ❌ | ❌ | ❌ (i) | ❌ (i) | ❌ |
| **S5L7000** | iPhone 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPhone 6 Plus | ❌ | ❌ | — | ✅ (6 Plus) | ❌ |
| **S5L7002** | iPod touch 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPad mini 4 | ❌ | ❌ | — | — | ✅ (i) |
| **S5L7001** | iPad Air 2 | ❌ | ❌ | — | — | ✅ (i) |
| **S5L8000 / S5L8003** | iPhone 6s, 6s Plus | ❌ | ❌ | — | ✅ | ✅ |
| **S5L8003** | iPhone SE (2016) | ❌ | ❌ | — | ✅ (i) | ✅ (i) |
| **S5L8002 / S5L8004** | iPad 5, iPad 6 | ❌ | ❌ | — | ✅ (i) | ✅ (i) |
| **S5L8001** | iPad Pro (A9X) | ❌ | ❌ | — | ✅ (i) | ✅ (i) |
| **S5L8010** | iPhone 7, 7 Plus | ❌ | ❌ | — | — | ✅ |
| **S5L8010** | iPod touch 7 | ❌ | ❌ | — | — | ✅ (i) |
| **S5L8011** | iPad Pro (A10X) | ❌ | ❌ | — | — | ✅ (i) |
| **S5L8015 / S5L8012** | iPhone 8, 8 Plus, iPhone X | ❌ | ❌ | — | — | ✅ |

</details>

<details>
<summary><b>Exynos hosts</b></summary>
<br>

| Chip (CPID) | Devices | primepwn | a6barking | gaster | checkra1n | palera1n |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: |
| **S5L8920** | iPhone 3GS | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8720 / S5L8922** | iPod touch 2, iPod touch 3 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPad 1 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPhone 4, iPod touch 4 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8950** | iPhone 5, 5c | ❌ | — | ❌ | ❌ | ❌ |
| **S5L8955** | iPad 4 | ❌ | — | ❌ | ❌ | ❌ |
| **S5L8960** | iPhone 5s | ❌ | ❌ | — | — | ❌ |
| **S5L8960** | iPad Air, iPad mini 2 | ❌ | ❌ | — | — | ❌ |
| **S5L7000** | iPhone 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPhone 6 Plus | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPod touch 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPad mini 4 | ❌ | ❌ | — | — | — |
| **S5L7001** | iPad Air 2 | ❌ | ❌ | — | — | — |
| **S5L8000 / S5L8003** | iPhone 6s, 6s Plus | ❌ | ❌ | ✅ | ✅ (i) | ✅ |
| **S5L8003** | iPhone SE (2016) | ❌ | ❌ | — | — | — |
| **S5L8002 / S5L8004** | iPad 5, iPad 6 | ❌ | ❌ | — | — | — |
| **S5L8001** | iPad Pro (A9X) | ❌ | ❌ | — | — | — |
| **S5L8010** | iPhone 7, 7 Plus | ❌ | ❌ | — | — | — |
| **S5L8010** | iPod touch 7 | ❌ | ❌ | — | — | — |
| **S5L8011** | iPad Pro (A10X) | ❌ | ❌ | — | — | — |
| **S5L8015 / S5L8012** | iPhone 8, 8 Plus, iPhone X | ❌ | ❌ | — | — | — |

</details>

<details>
<summary><b>HiSilicon Kirin hosts</b></summary>
<br>

| Chip (CPID) | Devices | primepwn | a6barking | gaster | checkra1n | palera1n |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: |
| **S5L8920** | iPhone 3GS | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8720 / S5L8922** | iPod touch 2, iPod touch 3 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPad 1 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPhone 4, iPod touch 4 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8950** | iPhone 5, 5c | ❌ | — | ❌ | ❌ | ❌ |
| **S5L8955** | iPad 4 | ❌ | — | ❌ | ❌ | ❌ |
| **S5L8960** | iPhone 5s | ❌ | ❌ | — | — | ❌ |
| **S5L8960** | iPad Air, iPad mini 2 | ❌ | ❌ | — | — | ❌ |
| **S5L7000** | iPhone 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPhone 6 Plus | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPod touch 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPad mini 4 | ❌ | ❌ | — | — | — |
| **S5L7001** | iPad Air 2 | ❌ | ❌ | — | — | — |
| **S5L8000 / S5L8003** | iPhone 6s, 6s Plus | ❌ | ❌ | — | — | — |
| **S5L8003** | iPhone SE (2016) | ❌ | ❌ | — | — | — |
| **S5L8002 / S5L8004** | iPad 5, iPad 6 | ❌ | ❌ | — | — | — |
| **S5L8001** | iPad Pro (A9X) | ❌ | ❌ | — | — | — |
| **S5L8010** | iPhone 7, 7 Plus | ❌ | ❌ | — | — | — |
| **S5L8010** | iPod touch 7 | ❌ | ❌ | — | — | — |
| **S5L8011** | iPad Pro (A10X) | ❌ | ❌ | — | — | — |
| **S5L8015 / S5L8012** | iPhone 8, 8 Plus, iPhone X | ❌ | ❌ | — | — | — |

</details>

<details>
<summary><b>Google Tensor hosts</b></summary>
<br>

| Chip (CPID) | Devices | primepwn | a6barking | gaster | checkra1n | palera1n |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: |
| **S5L8920** | iPhone 3GS | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8720 / S5L8922** | iPod touch 2, iPod touch 3 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPad 1 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPhone 4, iPod touch 4 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8950** | iPhone 5, 5c | ❌ | — | ❌ | ❌ | ❌ |
| **S5L8955** | iPad 4 | ❌ | — | ❌ | ❌ | ❌ |
| **S5L8960** | iPhone 5s | ❌ | ❌ | — | — | ❌ |
| **S5L8960** | iPad Air, iPad mini 2 | ❌ | ❌ | — | — | ❌ |
| **S5L7000** | iPhone 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPhone 6 Plus | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPod touch 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPad mini 4 | ❌ | ❌ | — | — | — |
| **S5L7001** | iPad Air 2 | ❌ | ❌ | — | — | — |
| **S5L8000 / S5L8003** | iPhone 6s, 6s Plus | ❌ | ❌ | — | — | — |
| **S5L8003** | iPhone SE (2016) | ❌ | ❌ | — | — | — |
| **S5L8002 / S5L8004** | iPad 5, iPad 6 | ❌ | ❌ | — | — | — |
| **S5L8001** | iPad Pro (A9X) | ❌ | ❌ | — | — | — |
| **S5L8010** | iPhone 7, 7 Plus | ❌ | ❌ | — | — | — |
| **S5L8010** | iPod touch 7 | ❌ | ❌ | — | — | — |
| **S5L8011** | iPad Pro (A10X) | ❌ | ❌ | — | — | — |
| **S5L8015 / S5L8012** | iPhone 8, 8 Plus, iPhone X | ❌ | ❌ | — | — | — |

</details>

<details>
<summary><b>Unisoc hosts</b></summary>
<br>

| Chip (CPID) | Devices | primepwn | a6barking | gaster | checkra1n | palera1n |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: |
| **S5L8920** | iPhone 3GS | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8720 / S5L8922** | iPod touch 2, iPod touch 3 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPad 1 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8930** | iPhone 4, iPod touch 4 | — | ❌ | ❌ | ❌ | ❌ |
| **S5L8950** | iPhone 5, 5c | ❌ | — | ❌ | ❌ | ❌ |
| **S5L8955** | iPad 4 | ❌ | — | ❌ | ❌ | ❌ |
| **S5L8960** | iPhone 5s | ❌ | ❌ | — | — | ❌ |
| **S5L8960** | iPad Air, iPad mini 2 | ❌ | ❌ | — | — | ❌ |
| **S5L7000** | iPhone 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPhone 6 Plus | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPod touch 6 | ❌ | ❌ | — | — | ❌ |
| **S5L7002** | iPad mini 4 | ❌ | ❌ | — | — | — |
| **S5L7001** | iPad Air 2 | ❌ | ❌ | — | — | — |
| **S5L8000 / S5L8003** | iPhone 6s, 6s Plus | ❌ | ❌ | — | — | — |
| **S5L8003** | iPhone SE (2016) | ❌ | ❌ | — | — | — |
| **S5L8002 / S5L8004** | iPad 5, iPad 6 | ❌ | ❌ | — | — | — |
| **S5L8001** | iPad Pro (A9X) | ❌ | ❌ | — | — | — |
| **S5L8010** | iPhone 7, 7 Plus | ❌ | ❌ | — | — | — |
| **S5L8010** | iPod touch 7 | ❌ | ❌ | — | — | — |
| **S5L8011** | iPad Pro (A10X) | ❌ | ❌ | — | — | — |
| **S5L8015 / S5L8012** | iPhone 8, 8 Plus, iPhone X | ❌ | ❌ | — | — | — |

</details>

### Known limitations

- **`checkra1n` handles one device per launch.** Upstream known issue: only the first attempt succeeds, relaunch the tool after every attempt.
- **A7 on MediaTek hosts** — both `gaster` and `checkra1n` fail consistently (tested 15/15 attempts). The same binaries work on Snapdragon. Exynos, Unisoc, Kirin and Tensor hosts with A7 have never been tested, so Snapdragon is the only host confirmed for A7.
- **A7 and `checkra1n` on Linux builds** — upstream lists "A7 devices will currently not work with the Linux version" as a known issue since 0.12.0. It did work on our Snapdragon host, but A7 on an Android host is unreliable by the developers' own admission.
- **A8 (iPhone 6) on Snapdragon with `checkra1n`** — reported as failing while `gaster` succeeds on the same host/device. This could be tester error rather than a real incompatibility; until proven otherwise, use `gaster` for A8.
- **Rootful `palera1n` FakeFS removal (`--force-revert -f`)** — on some devices `--force-revert -f` removes the jailbreak, but the FakeFS volume (~5–10 GB) stays on disk and is not reclaimed. We are looking into whether this is an `andra1n` issue or an upstream `palera1n` quirk, and will fix it in a future update if it is on our side.

---

## 🆘 Getting out of DFU / Recovery

1. **Disconnect the cable** from the Android host first.
2. Force a normal boot:
   - iPhone 7 and newer: hold **Volume Down + Power** for 10 s.
   - iPhone 8 / X and newer: press **Volume Up**, press **Volume Down**, then hold **Power** for 10 s.
   - iPhone 6s and older: hold **Home + Power** for 10 s.
3. Still black? Repeat from a fully powered-off state and keep holding until the Apple logo appears.
4. If the device is stuck in **Recovery** (not DFU), `palera1n -n`, `irecovery -n` or `futurerestore --exit-recovery` will kick it out.

**Rollback**

- `checkra1n`: run with `--force-revert`, or tap *Restore original files*.
- `palera1n` rootful: run with `--force-revert -f` *(note: the FakeFS volume may remain on disk even after the jailbreak is removed — see Known limitations above; only a full restore guarantees reclaiming the space)*.
- `palera1n` rootless: run with `--force-revert`.
- Stuck booting or bootlooping: restore via Finder / the Apple Devices app / `idevicerestore`. **This wipes the device.**

> [!IMPORTANT]
> **Save SHSH2 blobs before you restore.** After a restore you can only go to a version Apple still signs, and for `checkm8`-era devices on an old iOS that window is usually long gone — the device will be dragged to the newest signed firmware. If the device runs a rare or non-latest iOS, dump blobs first (e.g. with `blobsaver` on a PC) and keep them, otherwise the current version is gone for good.

---

## 🔧 Troubleshooting

| Symptom | Likely cause | Fix |
| :--- | :--- | :--- |
| `ret -110` (USB control transfer timeout) | Direct **USB-C to Lightning** cable | Use USB-A to Lightning via an OTG adapter — Type-C to Lightning does not work |
| `error code: -76` | Tool-side USB error code — the tool lost the device | Reconnect and retry; `andra1n` pre-creates the node to prevent the `ueventd` race, but a re-enumeration still kills the handle |
| `open (usb): No such file or directory` | Stale `/dev/bus/usb` path after re-enumeration | Retry with the app in the foreground |
| `libusb: error [op_init] could not find usbfs; cannot initialize libusb -99` | Android USB host subsystem / `/dev/bus/usb` wedged | Reboot the Android phone |
| PongoOS disconnects or stalls | Link dropped, or the phone went to sleep | Reconnect, retry, keep the screen on |
| `Device is already pwned` | Expected | Nothing to do — the pwn step is skipped on purpose |
| Tool starts and dies silently | Wrong build for the ABI, or a `glibc` binary | Re-download the preset (long-press it) |
| Second device fails with `checkra1n` | Only one device per launch (upstream issue) | Restart the run |
| `su` prompt never appears | Root manager missing or denied | Check Magisk / KernelSU / APatch |
| `gaster` and `checkra1n` fail on iPhone 5s | MediaTek host SoC | Use a Snapdragon host for A7 |
| `checkra1n` fails on iPhone 6, `gaster` succeeds | Possible tester error or `checkra1n` quirk on A8 | Use `gaster` for A8 until confirmed |
| Device won't boot after `checkra1n` on A11 | Passcode still set | Disable passcode and retry |
| Stuck in DFU / Recovery | — | See [Getting out](#-getting-out-of-dfu--recovery) |

---

## ❓ FAQ

**Do I really need root?**
Yes — root access is listed in **Requirements**. A rootless transport path exists (`UsbManager` fd + `libusb_wrap_sys_device`), but it's a separate project and not implemented here.

**Do I lose data?**
The jailbreak itself doesn't wipe anything. A restore does — and a restore also costs you the iOS version unless you saved blobs. Rootful `palera1n` writes a FakeFS that you should remove with `--force-revert -f` before updating.

**Will it work on my phone?**
Depends on the host's USB stack. Snapdragon is the only confirmed-good host for A7, MediaTek is the worst. Nothing is guaranteed, and the tables are not a promise.

**Does it work on iOS 17/18/26?**
`palera1n` covers 15.0 through 26.x, but each device stops at its own maximum version anyway. `checkra1n` — no, 14.8.1 is its ceiling.

**Why is there no A12+ support?**
Both supported jailbreaks (`checkra1n`, `palera1n`) are `checkm8`-based, and `checkm8` stops at A11.

**Why is there no A5 support?**
Nothing in the app pwns A5. `primepwn` can only feed an already-pwned A5.

**Can I use KernelSU or APatch?**
Yes, any root solution that provides a working `su`.

**Does the app need internet?**
Only to fetch presets and check GitHub Releases for app updates. After that it works offline.

**Does it phone home?**
No. No telemetry, no accounts.

---

## 🐛 Bug Reports

If you run into an issue, please open a [GitHub Issue](https://github.com/AstreelX/andra1n/issues). The diagnostic log already carries host SoC, kernel version, ROM, Android version, app version, CPID and the flags used, so you only need to attach it and add:

1. What you did, step by step, and where it broke
2. Connection setup (cable / OTG adapter / hub) and the root solution you use
3. Whether the device recovered, and how
4. The log file (long-press the `andra1n` title)

---

## 🤝 Contributing

- **Bug reports and feature requests** — open a [GitHub Issue](https://github.com/AstreelX/andra1n/issues). See **Bug Reports** above.
- **Device reports** — a row in the compatibility tables needs the host, the device and a log; post them in an issue.
- **Translations** — the UI and README localizations are welcome.
- **Pull requests** — welcome.

---

<details>
<summary><strong>🔨 Building from Source</strong></summary>

### Prerequisites
- **JDK 17 or newer** (the Gradle 9.5.0 wrapper requires JDK 17+; bytecode targets JVM 17)
- **Android SDK** with platform **API 35** (`compileSdk = 35`) — set `ANDROID_HOME` (or `sdk.dir` in `local.properties`)
- The Android NDK is **not** required to build the APK itself (the app is pure Kotlin with no bundled C/C++ sources)

### Build Steps

```bash
git clone https://github.com/AstreelX/andra1n.git
cd andra1n
./gradlew assembleDebug    # Windows: .\gradlew.bat assembleDebug
```

The debug APK (signed with the default debug key and ready to install) is written to:
`app/build/outputs/apk/debug/app-debug.apk`

For a release build:

```bash
./gradlew assembleRelease  # Windows: .\gradlew.bat assembleRelease
```

Release builds pick up an optional `signingConfig` from a local `keystore.properties` (ignored by Git). Without it, Gradle produces an **unsigned** APK at `app/build/outputs/apk/release/app-release-unsigned.apk` — sign it with your own keystore (`apksigner` or Android Studio) before installing.

> [!NOTE]
> `andra1n` does **not** bundle any exploit binaries inside the APK. All tools are downloaded at runtime via **Select ARM64** or imported manually from local storage.

### Building the Exploit Binaries (Optional)

The forked `aarch64` binaries (`gaster`, `primepwn`, `a6barking`) are built separately for Android (in Termux or with the Android NDK) against Android Bionic (`/system/bin/linker64`) with third-party dependencies (`libusb-1.0`, `libcrypto`, etc.) linked statically — desktop Linux `glibc` binaries will not run on Android. Build instructions live in their respective forks:

- `gaster`: [deeptypeflow/gaster](https://github.com/deeptypeflow/gaster)
- `primepwn`: [deeptypeflow/primepwn](https://github.com/deeptypeflow/primepwn)
- `a6barking`: [deeptypeflow/a6barking](https://github.com/deeptypeflow/a6barking)

`checkra1n` and `palera1n` (`v2.4` static `musl` build) are used unmodified from their upstream Linux `arm64` releases. Once built, any supported `arm64` ELF binary can be imported via **Select ARM64 → Choose local file…**.

</details>

---

### 💚 Credits

- **[deeptypeflow](https://github.com/deeptypeflow)** — original idea; forked and rebuilt exploit binaries ([`gaster`](https://github.com/deeptypeflow/gaster), [`primepwn`](https://github.com/deeptypeflow/primepwn), [`a6barking`](https://github.com/deeptypeflow/a6barking)) with static libraries for Android; testing and support throughout development, CloudTips.
- **[AstreelX](https://github.com/AstreelX)** — main coder, compiler, repo holder, crypto.
- **[AstNet](https://astnetx.com/)** — sponsor.
- **Vitaly** ([YouTube](https://www.youtube.com/@vitalyanasvyazi), [Telegram](https://t.me/vitalya_na_svyazi)) — tech blogger, tester.
- **[Dead'ok](https://t.me/nekruha42reg)** — tester.
- **[Maheron](https://t.me/Maheron_edition)** — tester.

### Exploits and tools

- **`primepwn`** ([LukeZGD/primepwn](https://github.com/LukeZGD/primepwn)) — C port of `steaks4uce` (pod2g, iPod touch 2), `limera1n` (geohot, iPhone 3GS / iPod touch 3) and `SHAtter` (pod2g & posixninja, A4) for `S5L8720`–`S5L8930`.
- **`gaster`** ([verygenericname's fork](https://github.com/verygenericname/gaster) of [0x7ff/gaster](https://github.com/0x7ff/gaster)) — `checkm8` (axi0mX) payload for A7–A11.
- **`a6barking`** — based on **`a6meowing`** by **kok3shidoll** ([kok3shidoll/a6meowing](https://github.com/kok3shidoll/a6meowing), archived since September 2025) via forks by **[DavidBuchanan314](https://github.com/DavidBuchanan314/a6meowing)** and **[LukeZGD](https://github.com/LukeZGD/a6meowing)**. Forked and rebuilt for Android by **deeptypeflow**. Upstream is read-only, so the forks are the source of truth.
- **`checkra1n`** ([checkra.in](https://checkra.in)) / **`palera1n`** ([palera1n](https://github.com/palera1n/palera1n)) — `checkm8`-based jailbreaks whose approach shaped this project.
- **`24Kpwn` family** (chronic, CPICH, ius, MuscleNerd, planetbeing, pod2g, posixninja) — legacy segment overflow exploited by earlier tools.

---

## 🔀 Forked & modified

The following binaries are patched by **deeptypeflow** and used as presets or local imports in `andra1n`. They are not bundled inside the APK — the app downloads them via **Select ARM64** or imports them from local storage. Upstream sources and licenses are preserved, and the full patched source lives in the fork so the GPL-3.0 source obligation is satisfied.

| Binary | Upstream | Changes |
| :--- | :--- | :--- |
| `primepwn` | **LukeZGD/primepwn** | Built statically for Android (`aarch64`); `PWND` string patched to `PWND:[andra1n]`; unbuffered logging. |
| `gaster` | **verygenericname/gaster** (fork of **0x7ff/gaster**) | Built for Android; `PWND` string patched to `PWND:[andra1n]`; Android USB handling tweaks (node handling, autosuspend); unbuffered logging. |
| `a6barking` | **kok3shidoll/a6meowing** (via **DavidBuchanan314** and **LukeZGD**) | Rebuilt for Android; `PWND` string patched to `PWND:[andra1n]`; unbuffered logging. |

`checkra1n` and `palera1n` are downloaded as-is from their upstream releases and are **not** modified by `andra1n`.

*`PWND:[andra1n]` replaces the original exploit tag in pwned DFU mode for consistency. Original names (`checkm8`, `limera1n`, `SHAtter`, `steaks4uce`, `meowing`) remain in source and are credited above.*

*This list is not exhaustive. If your work is used here and not credited, please open an issue.*

---

## 📦 Binary sources & verification

Every preset is fetched over HTTPS from a pinned location and version:

| Binary | Source | Pinned |
| :--- | :--- | :--- |
| `primepwn` | release assets of [deeptypeflow/primepwn](https://github.com/deeptypeflow/primepwn) | tag + commit |
| `gaster` | release assets of [deeptypeflow/gaster](https://github.com/deeptypeflow/gaster) | tag + commit |
| `a6barking` | release assets of [deeptypeflow/a6barking](https://github.com/deeptypeflow/a6barking) | tag + commit |
| `checkra1n` | [checkra.in](https://checkra.in) (0.12.4, Linux `arm64`) | version |
| `palera1n` | [palera1n releases](https://github.com/palera1n/palera1n/releases) (v2.4, Linux `arm64`) | version |

Each file is checked against a SHA-256 shipped with the app before it is ever executed under root. If a hash mismatches, the preset is rejected and the expected/actual digests are written to the log. Local imports are validated for `ELF64`/`aarch64` but cannot be hash-checked — they are yours.

---

## 📝 To-Do

- [ ] Expand compatibility testing (Exynos, Kirin, Tensor, Unisoc hosts, all iPads)
- [ ] Add more tested device configurations
- [ ] Translate README to other languages
- [ ] (More items to be added)

---

## 📄 License

The `andra1n` application code is licensed under the **GNU General Public License v3.0** — see the [LICENSE](LICENSE) and [NOTICE](NOTICE) files for details.

Exploit binaries used by `andra1n` retain their original upstream licenses:

| Binary | Upstream license |
| :--- | :--- |
| `primepwn` | **GPL-3.0** (**LukeZGD/primepwn**) |
| `gaster` | **Apache-2.0** (**0x7ff/gaster** / **verygenericname/gaster**) |
| `a6barking` (`a6meowing`) | **GPL-3.0** (**kok3shidoll/a6meowing**) |

All exploit binaries (including `checkra1n` and `palera1n`) are downloaded at runtime or imported by the user. **None of them are bundled with the `andra1n` APK.** Because `gaster` is Apache-2.0 and the other two are GPL-3.0, the patched sources stay publicly available in the forks listed above.
