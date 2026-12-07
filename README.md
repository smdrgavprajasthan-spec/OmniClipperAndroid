# OmniClipper for Android

An all-in-one Android app inspired by [operator-clipper](https://github.com/theoperatorlogs/operator-clipper), redesigned to run **locally on your Android phone** using your **Google AI Studio (Gemini) API key** — with **no gaming bias**, multi-platform resolutions, YouTube Live clipping, burned-in subtitles, AI captions/credits/hashtags/tags, and automated posting.

---

## How to Get the `.apk` on Your Phone (No Coding Needed!)

Because your Windows PC doesn't have Android Studio installed, the easiest way to get the `.apk` file without installing heavy developer tools is **GitHub's free cloud builder** (already set up inside `.github/workflows/build-apk.yml`):

1. Create a free account on [github.com](https://github.com) and click **New repository** (e.g. `omniclipper-android`).
2. On the new repository page, click **uploading an existing file**, drag-and-drop everything inside this `OmniClipperAndroid` folder (including the `.github` folder), and click **Commit changes**.
3. Click the **Actions** tab at the top of your GitHub repository.
4. Wait ~4–6 minutes for **Build OmniClipper APK** to finish with a green checkmark.
5. Open that workflow run, scroll to **Artifacts**, and download **OmniClipper-Android-APK**.
6. Unzip it on your Android phone and tap the `.apk` file to install (allow *"Install unknown apps"* if Android asks).

*(Alternative: If you prefer building on your PC, install **Android Studio**, open this `OmniClipperAndroid` folder, and click **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**.)*

---

## One-Time App Setup (Inside the App)

Open **OmniClipper** on your phone and go to the **Setup** tab:

### Step 1: Google AI Studio API Key (Required)
1. On your phone browser, open [aistudio.google.com](https://aistudio.google.com) and sign in with Google.
2. Tap **Get API key -> Create API key**.
3. Copy the key, paste it into **Step 1: Google AI Studio** in OmniClipper, and tap **Test Gemini Connection**.

### Step 2: YouTube Auto-Post Login (Optional, for Auto-Uploading Shorts & 16:9 Videos)
1. Go to [console.cloud.google.com](https://console.cloud.google.com) and create a project.
2. Search and enable **YouTube Data API v3**.
3. Go to **Google Auth Platform / OAuth consent screen**, set it to External, and publish (or add your Gmail as a Test User).
4. Go to **Credentials -> Create Credentials -> OAuth client ID -> Desktop app**.
5. Paste the **Client ID** and **Client Secret** into OmniClipper **Step 2**, then tap **Sign in with Google (YouTube)**.

### Step 3: Instagram & Facebook Auto-Post (Optional)
- **Easiest option (Zero setup):** Leave Step 3 blank and use the **Share IG/FB** button on any finished clip — it automatically copies your title, caption, credits & hashtags to your clipboard and opens Instagram/Facebook directly!
- **Full hands-free auto-post:** Requires an **Instagram Professional/Creator account** linked to a **Facebook Page**, plus a Meta Developer app token (`instagram_content_publish`, `pages_manage_posts`, `pages_read_engagement`). Paste the IDs and Tokens in Step 3 and tap **Test**.

---

## Daily Use (Once Set Up)

- **Clip any Video or Ended Live:** Paste a YouTube link (or tap **Share -> OmniClipper** directly inside the YouTube app!), pick your category (*Podcasts & Interviews*, *News & Tech*, *Education & Finance*, *Motivation*, *Comedy & IRL*, *Events*, or *Custom*), pick resolutions (`9:16`, `4:5`, `1:1`, `16:9`), and tap **Start Auto-Clipping**.
- **Clip Active YouTube Lives:** Go to the **Live** tab, add your YouTube Live channel URL (`/live`), and tap **Start Watching**. It captures rolling segments, sends them to Gemini, cuts clips, and auto-deletes raw chunks.
- **Review & Post:** Open the **Queue** tab to preview clips, edit captions/credits/hashtags/tags, or let **Auto-Post** publish on your schedule.
