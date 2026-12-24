# Play Console answers for Physio Saathi

Drafts for every form the Play Console asks you to fill in before the first release, written
from the code on 2026-12-20 (after Google sign-in backup and the deployable server were merged).
Work down the Console's **App content** page and the **Main store listing**, and copy across.

**These are drafts, not legal advice.** Google's form wording changes; where an option below
does not match what you see, pick the closest one and keep the reasoning. Anything in
`[SQUARE BRACKETS]` is yours to fill in. The Data safety answers live in
[DATA_SAFETY.md](DATA_SAFETY.md) and must agree with [PRIVACY.md](PRIVACY.md).

---

## 1. Create app

| Field | Answer |
|---|---|
| App name | **Physio Saathi** |
| Default language | **English (India) – en-IN** |
| App or game | **App** |
| Free or paid | **Free** (this cannot be changed to paid later) |
| Category (set in Store settings) | **Health & Fitness.** *Medical* is the other candidate; it invites closer review and suits apps that give clinical information. Physio Saathi helps people follow a plan someone else wrote, which is Health & Fitness. |
| Contact email | [AN EMAIL ADDRESS SOMEBODY READS — shown publicly on the listing] |

---

## 2. App content

### Privacy policy
[THE PUBLIC URL WHERE YOU HOST PRIVACY.md — e.g. a GitHub Pages page. A file in the
repository is not accepted.]

### App access
The app opens on an account screen, so reviewers need to know how to get in.

> **All or some functionality is restricted.** The app opens on a login page and cannot be used
> without an account. Logging in needs the internet. Choose *Patient* or *Doctor* at the top.
> Patient: [TEST PATIENT EMAIL AND PASSWORD]. Doctor: [TEST DOCTOR EMAIL AND PASSWORD], already
> linked to the test patient.

### Ads
**No, my app does not contain ads.** Checked: no ads library in `gradle/libs.versions.toml`.

### Content rating (IARC questionnaire)
- Category: **All other app types** (sometimes worded "Utility, Productivity, Communication, or Other")
- Violence, sexuality, language, horror, gambling: **No** to all
- Controlled substances: **No.** The medicine tracker holds the patient's own prescribed
  medicines; the question is about recreational drugs, alcohol and tobacco.
- Do users interact or exchange content with each other? **No**
- Does the app share the user's current physical location with other users? **No**
- Digital purchases? **No**
- Unrestricted internet / web browser? **No**

Expected result: **Everyone / 3+** (IARC), which is what an exercise app should get.

### Target audience and content
**This one is your decision** (see the Children section of PRIVACY.md). The consequences:

- **18 and over only:** simplest. Families policy does not apply. Say in PRIVACY.md that the app
  is not for under-18s.
- **Include 13–17:** allowed, but Play expects the app and listing to be suitable for teens and
  India's DPDP Act needs a parent's verifiable consent for anyone under 18.
- **Include under 13:** brings in Google's **Families policy**, which only allows SDKs that
  are self-certified for children. MediaPipe's bundled telemetry component (see
  `app/build.gradle.kts`) is the problem there. Not recommended for the first release.

Whichever you choose: **Is the app's appeal designed for children? No.**

### News app
**No.**

### Government app
**No** (it is a student project, not issued by a government body).

### Financial features
**My app doesn't provide any financial features.**

### Health apps declaration
Physio Saathi handles health data, so it gets this declaration. Tick the features it has:

- **Activity and fitness** — exercise sessions, rep counting, walking and step counts
- **Medication and treatment management** — medicine reminders and the dose tracker
- **Physical therapy / rehabilitation**, if the form lists it (it is the app's whole purpose);
  otherwise **Disease and condition management**

Do **not** tick anything about diagnosis, clinical decision support, or Health Connect: the app
does not diagnose, does not tell anyone what treatment to have, and does not read or write
Health Connect.

When asked about regulatory status: **not a regulated medical device.** It does not diagnose,
treat or prevent disease; it helps somebody follow exercises a doctor already prescribed. The
app says so on first launch and in the store listing below.

> **Before you submit this:** every joint-angle threshold in `engine/ExerciseDefinitions.kt` is
> still a placeholder awaiting physiotherapist review (see RELEASE_CHECKLIST.md). A health app
> giving form feedback with unreviewed numbers is the thing most likely to get it pulled — and
> more to the point, the thing most likely to mislead a patient.

### Data safety
See [DATA_SAFETY.md](DATA_SAFETY.md). Updated on 2026-12-20 for Google sign-in, which now sends
Google's account id for the person to the server — so **User IDs** is now declared.

### Account deletion
Play asks for two things, because everybody creates an account:
- **In-app deletion:** done for patients — Settings → Backup → Delete the account. **Not yet for doctor
  and family accounts**, which Play's rule also covers.
- **A web link** where somebody can ask for deletion without installing the app:
  [URL OF A PAGE WITH YOUR EMAIL ADDRESS OR A FORM — IT HAS TO EXIST AND YOU HAVE TO ANSWER IT]

### Foreground service permissions
The app declares `FOREGROUND_SERVICE_LOCATION` (for `location.RideService`), so Play asks you
to justify it. Draft:

- **Task type:** *Location* — user-initiated activity tracking.
- **Description:**
  > When the patient starts recording a walk or a bicycle ride, the app runs a foreground
  > service with a visible notification so it can measure the distance travelled from GPS while
  > the screen is off or the phone is in a pocket. The patient starts and stops it themselves;
  > it never starts on its own. Only the running total in metres is kept — coordinates are not
  > stored or sent anywhere. Without this, a ride could not be measured, because the step
  > counter sees nothing while somebody pedals.
- **Impact if deferred or interrupted:** the distance for that walk or ride is lost.
- **Video:** Play asks for a link to a short video showing the feature. [RECORD A 30-SECOND
  SCREEN RECORDING: start a ride, show the notification, stop it, show the distance. Upload it
  unlisted to YouTube and paste the link.]

### Location permissions
The app asks for **fine location while in use only** — there is no `ACCESS_BACKGROUND_LOCATION`
— so Play's background-location declaration does **not** apply. If the Console asks anyway,
answer that location is used only during a user-started recording with a visible notification.

### Exact alarms
`SCHEDULE_EXACT_ALARM` is used for medicine and exercise reminders, which have to fire at the
time the patient set. It is the user-granted permission (not `USE_EXACT_ALARM`, which Play
restricts to alarm-clock and calendar apps), and the app asks for it on the reminders screen.
No separate declaration is normally needed; if the Console asks, give that sentence.

### Other permissions — no declaration needed
`CAMERA` (pose detection, frames never stored), `ACTIVITY_RECOGNITION` (step counter),
`POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED` (re-arming reminders after a restart),
`INTERNET` and `ACCESS_NETWORK_STATE` (login, saved records).

---

## 3. Main store listing

Limits: name 30 characters, short description 80, full description 4000.

### English (en-IN) — default

**App name:** Physio Saathi

**Short description** (78 characters):

> Your home physio exercises, counted and checked by your camera, in 3 languages

**Full description:**

> Physio Saathi helps you do the home exercises and take the medicines your doctor or
> physiotherapist prescribed after a fracture, injury or surgery — in English, Punjabi or Hindi.
>
> **Exercises, step by step**
> Each exercise is shown with a moving figure and simple steps. The app speaks the
> instructions aloud, so you can follow along without reading the screen.
>
> **Your camera counts your reps**
> Prop your phone up and the app tracks your body to count each repetition and warn you about
> common form mistakes, such as a knee going too far forward. Everything happens on your phone:
> no video is saved or sent anywhere.
>
> **Your plan, from your doctor**
> Give your doctor your ID. The exercises and medicines they choose appear in the app by themselves,
> and it tells you when something changes.
>
> **Reminders for exercises and medicines**
> The app reminds you when it is time. Mark each dose as taken and see what you missed.
>
> **Walks and rides**
> Count your daily steps, and record a walk or a bicycle ride to see how far you went.
>
> **See your progress**
> A daily streak, charts of how far your joint moves, and how much of your plan you finished
> each week.
>
> **A report for your doctor**
> Make a one-page PDF of your progress and share it on WhatsApp or by email before your next
> visit.
>
> **Private by design**
> You log in once; after that the exercises and reminders work without internet. Your records are
> saved to your own account, so a new phone brings them back. Only you, and family or a doctor you
> invite, can read them, and you can turn the online copy off. No ads, and no analytics about how you
> use the app. (The camera pose-detection library includes a Google component that can send
> usage statistics about that feature to Google; see the privacy policy.)
>
> **Important:** Physio Saathi helps you follow your doctor's plan. It does not diagnose, prescribe
> or replace your doctor or physiotherapist. Stop any exercise that hurts and ask them.
>
> Made by polytechnic students in Punjab for the Punjab Polytechnics Innovation Challenge 2026–27.

### Punjabi (pa-IN) — NEEDS A NATIVE SPEAKER CHECK BEFORE USE

Machine-shaped wording in a health listing reads as untrustworthy at best. Have somebody fluent
read these aloud before pasting them in.

**Short description:**

> ਘਰ ਵਿੱਚ ਫਿਜ਼ੀਓ ਕਸਰਤਾਂ — ਕੈਮਰਾ ਗਿਣਤੀ ਕਰੇ ਅਤੇ ਸਹੀ ਤਰੀਕਾ ਦੱਸੇ, 3 ਭਾਸ਼ਾਵਾਂ ਵਿੱਚ

**Full description:**

> ਫਿਜ਼ੀਓ ਸਾਥੀ ਹੱਡੀ ਟੁੱਟਣ, ਸੱਟ ਲੱਗਣ ਜਾਂ ਅਪਰੇਸ਼ਨ ਤੋਂ ਬਾਅਦ ਤੁਹਾਡੇ ਡਾਕਟਰ ਜਾਂ ਫਿਜ਼ੀਓਥੈਰੇਪਿਸਟ ਵੱਲੋਂ ਦੱਸੀਆਂ
> ਕਸਰਤਾਂ ਕਰਨ ਅਤੇ ਦਵਾਈਆਂ ਸਮੇਂ ਸਿਰ ਲੈਣ ਵਿੱਚ ਤੁਹਾਡੀ ਮਦਦ ਕਰਦਾ ਹੈ — ਪੰਜਾਬੀ, ਹਿੰਦੀ ਜਾਂ ਅੰਗਰੇਜ਼ੀ ਵਿੱਚ।
>
> • ਹਰ ਕਸਰਤ ਹਿੱਲਦੀ ਤਸਵੀਰ ਅਤੇ ਸੌਖੇ ਕਦਮਾਂ ਨਾਲ, ਬੋਲ ਕੇ ਸਮਝਾਈ ਜਾਂਦੀ ਹੈ।
> • ਫ਼ੋਨ ਦਾ ਕੈਮਰਾ ਤੁਹਾਡੀਆਂ ਗਿਣਤੀਆਂ ਗਿਣਦਾ ਹੈ ਅਤੇ ਗ਼ਲਤ ਤਰੀਕੇ ਬਾਰੇ ਦੱਸਦਾ ਹੈ। ਕੋਈ ਵੀਡੀਓ ਨਾ ਸੰਭਾਲੀ ਜਾਂਦੀ ਹੈ, ਨਾ ਭੇਜੀ ਜਾਂਦੀ ਹੈ।
> • ਕਸਰਤਾਂ ਅਤੇ ਦਵਾਈਆਂ ਲਈ ਯਾਦ-ਦਹਾਨੀਆਂ।
> • ਰੋਜ਼ਾਨਾ ਕਦਮ, ਸੈਰ ਅਤੇ ਸਾਈਕਲ ਦੀ ਦੂਰੀ।
> • ਤੁਹਾਡੀ ਤਰੱਕੀ ਦੇ ਚਾਰਟ, ਅਤੇ ਡਾਕਟਰ ਲਈ ਇੱਕ ਸਫ਼ੇ ਦੀ PDF ਰਿਪੋਰਟ, ਜੋ WhatsApp 'ਤੇ ਭੇਜੀ ਜਾ ਸਕਦੀ ਹੈ।
> • ਇੱਕ ਵਾਰ ਲੌਗ ਇਨ ਕਰਨ ਤੋਂ ਬਾਅਦ ਕਸਰਤਾਂ ਅਤੇ ਯਾਦ-ਦਹਾਨੀਆਂ ਬਿਨਾਂ ਇੰਟਰਨੈੱਟ ਚੱਲਦੀਆਂ ਹਨ। ਤੁਹਾਡਾ ਰਿਕਾਰਡ ਤੁਹਾਡੇ ਆਪਣੇ ਖਾਤੇ ਵਿੱਚ ਸੰਭਾਲਿਆ ਜਾਂਦਾ ਹੈ। ਇਸਨੂੰ ਸਿਰਫ਼ ਤੁਸੀਂ, ਅਤੇ ਤੁਹਾਡੇ ਸੱਦੇ ਪਰਿਵਾਰ ਜਾਂ ਡਾਕਟਰ, ਪੜ੍ਹ ਸਕਦੇ ਹਨ। ਕੋਈ ਇਸ਼ਤਿਹਾਰ ਨਹੀਂ। <!-- TODO native-speaker check: login and online records -->
>
> ਜ਼ਰੂਰੀ: ਫਿਜ਼ੀਓ ਸਾਥੀ ਤੁਹਾਡੇ ਡਾਕਟਰ ਦੀ ਯੋਜਨਾ ਮੰਨਣ ਵਿੱਚ ਮਦਦ ਕਰਦਾ ਹੈ। ਇਹ ਡਾਕਟਰ ਜਾਂ ਫਿਜ਼ੀਓਥੈਰੇਪਿਸਟ ਦੀ ਥਾਂ ਨਹੀਂ ਲੈਂਦਾ।
> ਜੇ ਕੋਈ ਕਸਰਤ ਕਰਦਿਆਂ ਦਰਦ ਹੋਵੇ ਤਾਂ ਰੁਕ ਜਾਓ ਅਤੇ ਉਹਨਾਂ ਨੂੰ ਪੁੱਛੋ।

### Hindi (hi-IN) — NEEDS A NATIVE SPEAKER CHECK BEFORE USE

**Short description:**

> घर पर फ़िज़ियो एक्सरसाइज़ — कैमरा गिनती करे और सही तरीका बताए, 3 भाषाओं में

**Full description:**

> फ़िज़ियो साथी हड्डी टूटने, चोट या ऑपरेशन के बाद आपके डॉक्टर या फ़िज़ियोथेरेपिस्ट की बताई एक्सरसाइज़ करने
> और दवाइयाँ समय पर लेने में आपकी मदद करता है — हिंदी, पंजाबी या अंग्रेज़ी में।
>
> • हर एक्सरसाइज़ चलती तस्वीर और आसान चरणों के साथ, बोलकर समझाई जाती है।
> • फ़ोन का कैमरा आपके रेप्स गिनता है और गलत तरीके के बारे में बताता है। कोई वीडियो न सेव होता है, न भेजा जाता है।
> • एक्सरसाइज़ और दवाइयों के लिए रिमाइंडर।
> • रोज़ के कदम, सैर और साइकिल की दूरी।
> • आपकी प्रगति के चार्ट, और डॉक्टर के लिए एक पन्ने की PDF रिपोर्ट, जिसे WhatsApp पर भेजा जा सकता है।
> • एक बार लॉग इन करने के बाद एक्सरसाइज़ और रिमाइंडर बिना इंटरनेट के चलते हैं। आपका रिकॉर्ड आपके अपने खाते में सेव होता है। इसे सिर्फ़ आप, और आपके बुलाए परिवार या डॉक्टर, पढ़ सकते हैं। कोई विज्ञापन नहीं। <!-- TODO native-speaker check: login and online records -->
>
> ज़रूरी: फ़िज़ियो साथी आपके डॉक्टर की योजना का पालन करने में मदद करता है। यह डॉक्टर या फ़िज़ियोथेरेपिस्ट की जगह नहीं लेता।
> अगर किसी एक्सरसाइज़ में दर्द हो तो रुक जाएँ और उनसे पूछें।

### Graphics Play requires
- **App icon:** 512 × 512 PNG (32-bit, up to 1 MB). Export it from the launcher icon.
- **Feature graphic:** 1024 × 500 PNG or JPEG. The Instagram launch image works as a starting
  point, re-cropped.
- **Phone screenshots:** at least 2, between 320 and 3840 px on each side, 16:9 or 9:16. Take
  them on a real phone: the exercise screen with the camera on, the plan, reminders, progress
  charts, the PDF report. One screenshot per language is worth the effort for this audience.

## YouTube demonstrations

- Exercise Video tabs open YouTube demonstration videos in the YouTube app or
  browser; nothing is fetched until the patient taps. No data is shared by
  the app itself for this, but YouTube's own policies apply once opened.
