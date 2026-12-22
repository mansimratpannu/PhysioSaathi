> ## Before you publish this
>
> **This is a careful draft, not legal advice, and I am not a lawyer.** It describes
> accurately what the code in this repository does, which is the hard part and the part most
> policies get wrong. What it cannot do is tell you whether it satisfies the law where your
> users are. Have somebody qualified read it, particularly on India's Digital Personal Data
> Protection Act 2023, under which health data is sensitive and a rehabilitation app that
> stores it has duties beyond a notice.
>
> **Fill in everything in `[SQUARE BRACKETS]`.** The policy is wrong until you do — some of it
> is wrong in ways that matter, such as who is answerable for the data.
>
> **Google Play needs this at a public web address**, not in a repository. A GitHub Pages site
> or any static host is enough. The URL goes in the Play Console listing.
>
> **Translate it.** This app speaks Punjabi, Hindi and English because its users do. A policy
> only in English is of little use to the person it is about, whatever the law accepts.
>
> **Keep it true.** Every claim below was checked against the code on 2026-12-16. If the app
> starts collecting something new, this file changes in the same commit — a policy that has
> drifted from the software is worse than none, because people have relied on it.
>
> Delete this whole block before publishing.

---

# Privacy policy for Physio Saathi

**Last updated:** [DATE YOU PUBLISH THIS]

**Who is responsible for your information:** [YOUR NAME OR THE ORGANISATION'S, AND ITS ADDRESS]

**How to reach us:** [AN EMAIL ADDRESS SOMEBODY ACTUALLY READS]

## The short version

Physio Saathi is a rehabilitation app. It keeps your exercise plan, your progress and the
details you enter **on your own phone**. It works completely without an internet connection.

Nothing about your health is sent anywhere unless you set up a backup yourself. Once backup is
connected it runs automatically about once a day unless you turn that off in Settings. There is no advertising, no analytics about how you use the app, and nothing is sold or
shared with anybody for marketing.

The rest of this explains it properly.

## What the app keeps on your phone

All of this is stored only on your device unless you turn on backup:

**About you**
- Your name, and your doctor's name if you enter it
- Your next and last appointment dates, if you enter them
- Your age, height and weight
- What you are using the app for (recovering from an injury, losing weight, getting stronger,
  staying healthy, managing a condition)
- Which part of the body is affected, which side, how much pain you have at rest, how recent
  the injury is, how freely you can move, and whether you feel unsteady

**What you do**
- Your exercise plan: which exercises, how many sets and repetitions, how often
- Every finished exercise session: when, how long, how many repetitions, how many had a form
  warning, your best joint angle, whether you stopped because of pain, and the pain level you
  reported
- Your medicines, their doses and times, and which doses you marked as taken
- Walks and other activities you recorded, with steps, distance, duration and estimated energy
- Your daily step totals
- Your settings, including language, sound and voice, reminders and your step goal

Some of this is **health information about you**. That is the point of the app, and it is why
it stays on your phone by default.

### Android's own backup is switched off

The app sets `allowBackup="false"`. Android will not copy Physio Saathi's data into your Google
account or onto a new phone. The only way data leaves your phone is the backup described below,
which you set up yourself.

## The camera

Physio Saathi uses the camera to count repetitions and check your form.

**No photographs or video are ever saved, and none are ever sent anywhere.** Each frame is
examined on your phone, the positions of your joints are measured from it, and the frame is
thrown away immediately. Only numbers — angles and counts — are kept.

The camera is used only while an exercise session is open on the screen. The app asks for camera
permission, and you can refuse: you can still use the plan, reminders, walks and everything else.

## Steps and activity

With your permission, the app reads the step counter built into your phone, so your daily total
includes walking you did without opening the app. It reads that counter when you open the app,
while you are recording an activity, and about every half hour.

## Where you went

**The app asks for location permission so it can measure how far you walked or rode.** You do not
have to give it. Everything else in the app works without it.

If you allow it:

- The app listens to the satellites **only while you are recording an activity** -- from the moment
  you tap Start until you tap Stop. A notification shows on your phone for the whole of that time,
  so you can always see when it is listening.
- It stops the moment the activity ends. The app has no background location permission at all, so it
  cannot listen when you are not recording, and nothing starts it when your phone switches on.
- **Your coordinates are never written down.** The app adds up the distance as you go and keeps only
  the total in metres, stored with that activity like the time and the step count. There is no route,
  no map and no history of places. Nobody, including us, can tell from your records where you were.

If you do not allow it, nothing is lost that you had before: a walk or a run is measured with the step
counter and your height, as it always was, and for a bicycle you can type the distance in yourself.

## Your account and your password

The app asks you to make an account so that somebody who picks up your phone cannot read your
health records.

**Your password is never stored.** What is stored is a scrambled form of it (a PBKDF2-HMAC-SHA256
hash with a random salt), from which the password cannot be read back. The same is true of the
answer to your security question.

Signing in needs no internet connection. It is checked against what is on your phone.

**Signing in with Google instead.** If you choose *Sign in with Google*, Google's own account
screen confirms who you are and gives the app your email address, your name and Google's id
for your account. The name is kept on your phone to greet you. If you also use backup, the
Firebase (Google) receives your email address and Google account id so it can find your backup again. A Google account has no password with Physio Saathi; Google handles that.

## Backup — the only time anything leaves your phone

Backup does nothing until you connect it and sign in to Firebase. Once connected, it
runs **automatically about once a day** unless you turn "Back up automatically every day" off in
Settings → Backup, and also whenever you press **Back up now**. Data is sent at
no other time.

When it runs, the app sends **your email address** (so Firebase knows whose backup it
is) and **one copy of**:

- your name, and your doctor's name if you entered it
- your appointment dates, if you entered them
- your age, height and weight
- what you are using the app for, which part of the body is affected, which side, your pain at
  rest, how recent the injury is, how freely you can move, and whether you feel unsteady
- your exercise plan
- your finished exercise sessions, including repetitions, form warnings, joint angles and any
  pain you reported
- your medicines, their doses and times, and which doses you marked as taken
- your walks and recorded activities
- your daily step totals, and your step goal

**This includes health information about you, and your name alongside it.** That is what makes a
restore work: without your height the app cannot turn steps into a distance, and without your age,
weight and condition it cannot suggest exercises. If you would rather none of it left the phone,
do not set up backup — everything in the app works without it.

It does **not** send:

- your password, its scrambled form, or the answer to your security question
- anything from the camera
- anything about this phone rather than about you: your language, sound and voice settings,
  which camera you use, or your reminder times

In other words, what is sent is you and what you have done; what lets somebody sign in as you,
and the settings belonging to this handset, are not.

**Where it goes:** to Firebase Authentication and Cloud Firestore, run by Google as our service provider. The Firestore database is created in Mumbai, India (`asia-south1`); Firebase Authentication account data is handled by Google and is not pinned to that region. Only the latest backup is kept, until you delete it. [CONFIRM PROJECT, REGION AND CONTACT DETAILS BEFORE PUBLISHING.]

**The connection is encrypted.** Firebase connections use TLS. Access is controlled by Firestore security rules: only you can write or delete your backup, and only family/doctor accounts you invite (verified email) can read it.

**What Firebase keeps:** your email address, Firebase account id, a scrambled form of your password if you made one (or Google account id), family/doctor links and proposals, and your most recent backup. Each new backup replaces the one before it. We do not use Firebase Analytics or Crashlytics.

## Optional AI suggestions and demonstration videos

The exercise advisor works on your phone. If you tap **Ask AI** and agree
to the dialog, the app sends only your age, height, weight, goal, affected
area, pain and recent progress numbers to Google's Gemini AI (via Firebase
AI Logic) to rank exercises. No name, email or phone number is sent.
This uses Google's free tier, and Google may use free-tier content to
improve its products. Suggestions are checked by the app's own safety
rules, and nothing is added to your plan unless you tap Add. If you never
tap Ask AI, nothing is sent for this feature.

Each exercise also has a **Watch on YouTube** button. Tapping it opens
YouTube (Google) in your browser or the YouTube app, which has its own
privacy policy and tracking. Nothing is fetched from YouTube until you tap.

## Sharing with family and your doctor

If you use **Settings → Family & doctor**, you can invite a family member or your doctor to
see how you are doing. They sign in on their own phone with their own account and a one-time
code you share with them, and they can then read the backup described above: your exercises,
medicines and progress. They cannot change anything themselves. A doctor can suggest changes
to your exercise plan, which you see in plain language and can accept or decline; nothing
changes unless you accept, and medicine changes are never made automatically. This only works
while backup is connected, because what they see is your backup, as of the last time your
phone backed up -- it is not live.

You can cancel an unused invite, or remove a family member or doctor, at any time in
Settings → Family & doctor, and removing them stops their access straight away, including
any suggestions they have already sent. A copy of your progress is kept on their phone so
they can look while offline; signing out on their phone deletes that copy, but only removing
them from your phone ends the link itself. Nobody is linked unless you create a code and
share it, and the code stops working once it is used or expires.

## Sharing a report with your doctor

The app can make a PDF report of your progress and let you send it to somebody — by email, a
messaging app, or whatever you choose.

That is entirely your decision, made each time. Once you send it, the report is in the hands of
whatever app and service you sent it through, and this policy no longer covers it. The report is
kept temporarily on your phone and can be deleted from within the app.

## Other companies' software inside the app

Physio Saathi uses **Google MediaPipe** to find the position of your body in the camera picture.
That work happens on your phone.

**Honest disclosure:** MediaPipe includes a Google component that can send usage statistics about
the pose-detection feature to Google. Earlier versions of this app had no internet permission at
all, so it could not. Now that the app can go online for backup, it can. We do not control what
that component sends and we receive none of it.

[REMOVE THIS PARAGRAPH IF YOU LATER SUCCEED IN STRIPPING THAT COMPONENT OUT. THE ATTEMPT AND WHY
IT WAS REVERTED ARE RECORDED IN `app/build.gradle.kts`.]

Nothing else in the app contacts any other company.

## What the app never does

- No advertising, and no advertising identifiers
- No analytics about how you use the app
- No selling, renting or sharing of your information with anybody for marketing
- No location history, no route and no map: only a total distance, and only while recording
- No background location: the app cannot find you when you are not recording an activity
- No contacts, photo library, microphone or call records
- No account created for you anywhere without you doing it
- No tracking of you across other apps or websites

## How long your information is kept, and how to delete it

**On your phone:** until you delete it. Settings has an option to clear everything the app holds.
Uninstalling the app also removes all of it, and because Android's own backup is switched off
there is no copy left behind.

**In Firebase:** until you delete it, which you can do from inside the app. Settings →
Backup has two buttons, and both need your password, because the server will not take
instructions from somebody who cannot sign in:

- **Delete the backup** removes the copy on the server and keeps your account, so you can back up
  again later.
- **Delete the account** removes the account and its backup from the server altogether.

Both are immediate and cannot be undone. Neither touches anything on your phone: your plan, your
history and your sign-in on this phone are left exactly as they are. **Clearing your data in the
app is the other way round** — it clears the phone and does not reach the server, so if you want
both gone, do both.

[IF YOU RUN A SERVER FOR YOUR USERS, ALSO PUT A WEB ADDRESS HERE WHERE SOMEBODY CAN ASK YOU TO
DELETE THEIR ACCOUNT WITHOUT INSTALLING THE APP. GOOGLE PLAY REQUIRES ONE.]

## Your rights

Depending on where you live, you may have the right to see a copy of your information, correct
it, delete it, or object to how it is used. Because almost everything is on your own phone, you
can do most of this directly in the app, without asking anybody.

For anything held in Firebase, write to [YOUR CONTACT EMAIL] and we will [SAY WHAT YOU
WILL DO AND WITHIN WHAT TIME].

[IF YOUR USERS ARE IN INDIA, A LAWYER SHOULD CHECK THIS SECTION AGAINST THE DIGITAL PERSONAL DATA
PROTECTION ACT 2023. IF ANY ARE IN THE EU OR UK, THE GDPR APPLIES AND YOU WILL NEED A LAWFUL
BASIS NAMED FOR EACH USE, AND EXPLICIT CONSENT FOR HEALTH DATA.]

## Children

[DECIDE AND STATE A POSITION. A REHABILITATION APP MAY WELL BE USED BY OR FOR A CHILD AFTER AN
INJURY. IF YOU ALLOW THAT, SAY HOW A PARENT CONSENTS AND HOW THEY REACH YOU; IF YOU DO NOT, SAY
THE APP IS NOT FOR UNDER-[AGE]S. GOOGLE PLAY WILL ASK YOU THIS, AND INDIA'S DPDP ACT TREATS
CHILDREN'S DATA SEPARATELY.]

## Medical disclaimer

Physio Saathi does not prescribe, diagnose or replace a physiotherapist. The exercises, angles
and suggestions in it are general information. Your doctor or physiotherapist knows your case.
Stop if an exercise hurts, and ask them.

## Changes to this policy

If what the app collects changes, this policy changes with it, and the date at the top changes.
[SAY HOW YOU WILL TELL EXISTING USERS — IN THE APP, OR ON THE STORE LISTING.]
