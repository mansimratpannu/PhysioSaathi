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

Physio Saathi is a rehabilitation app. You log in with an account, and your exercise plan, your
progress and the details you enter are kept **on your phone and in your account online**, so that a
lost or broken phone does not take them with it.

You can stop the online copy at any time in Settings → Backup, and delete it there. Only you, and
family or a doctor you invite yourself, can read it. There is no advertising, no analytics about how
you use the app, and nothing is sold or shared with anybody for marketing.

The rest of this explains it properly.

## What the app keeps on your phone

All of this is stored on your device. The section on your online records says what is also saved to
your account:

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
- Your settings, including language, sound and voice, and reminders

Some of this is **health information about you**. That is the point of the app, and it is why
only you and the people you invite or accept can read it.

### Android's own backup is switched off

The app sets `allowBackup="false"`. Android will not copy Physio Saathi's data into your Google
account or onto a new phone. Your records leave your phone only as described below,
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

Everybody who uses the app logs in: patients, doctors, and family members. The login is run by
**Firebase Authentication**, a Google service, and needs an internet connection. After that the app
opens without one.

When you make an account we keep your **email address**, your **name**, and whether you said you are a
**patient**, a **doctor** or a **family member**. Saying you are a doctor does not let you see
anybody: only a patient does, by giving them an invite code or accepting their request.

Every patient and doctor also gets an **ID**, such as PT-7K4M-2QXX. Give yours to your doctor so they
can ask to add you. It does not contain your name, and somebody who has it can ask, but sees nothing
about you unless you accept.

**If you are a patient, your email address also finds your ID.** Once you have verified your email
address, anybody logged in with a verified account who already knows that address can look it up. They
then learn that it belongs to a patient who uses this app, and your ID. They do not learn your name or see any
of your records unless you accept their request. Deleting your account removes this.

**We never see or store your password.** It goes over an encrypted connection to Firebase
Authentication, which keeps it in a scrambled form. It is not kept on your phone. If you forget it,
Firebase sends a link to your email address to set a new one.

**Logging in with Google instead.** If you choose Google, Google's own account screen confirms who you
are and gives the app your email address, your name and Google's id for your account. There is then no
password with Physio Saathi; Google handles that.

## Your records online

If you are a patient, your records are saved to your account in **Cloud Firestore**, a Google
database. This happens when you log in, a few seconds after something changes, about once a day as a
check, and when you press **Back up now**. If there is no connection it waits until there is one.

You can turn off **Save changes automatically**, or turn off **Back up my records**, in
Settings → Backup. With the second one off, nothing new is sent at all.

What is saved is:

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
- your weight measurements
- your daily step totals and the awards you have earned

**This includes health information about you, and your name alongside it.** That is what makes a
new phone work: without your height the app cannot turn steps into a distance, and without your
weight it cannot estimate calories. If you would rather your
records did not leave the phone, turn off **Back up my records** — the exercises, reminders and
progress charts all work without it.

It does **not** send:

- anything from the camera
- anything about this phone rather than about you: your language, sound and voice settings,
  which camera you use, or your reminder times

**Where it goes:** to Firebase Authentication and Cloud Firestore, run by Google as our service provider. The Firestore database is created in Mumbai, India (`asia-south1`); Firebase Authentication account data is handled by Google and is not pinned to that region. Only the current version of your records is kept, until you delete it. [CONFIRM PROJECT, REGION AND CONTACT DETAILS BEFORE PUBLISHING.]

**The connection is encrypted.** Firebase connections use TLS. Access is controlled by Firestore security rules: only you can write or delete your records, and only family/doctor accounts you invite or accept (verified email) can read it.

**What Firebase keeps:** your email address, name, role and ID, Firebase account id, a scrambled form of your password if you made one (or Google account id), when you made the account and last logged in, family/doctor links and requests, the plan your doctor sent, and your records. We do not use Firebase Analytics or Crashlytics.

## Demonstration videos

Each exercise has a **Video** tab, which plays a video from YouTube (Google) inside the app.
Opening the tab connects your phone to YouTube, which has its own privacy policy and
tracking. We use YouTube's privacy-enhanced player. Nothing is fetched from YouTube until you
open the tab.

## Sharing with family and your doctor

In **Settings → My doctor** and **Settings → Family**, you can invite a family member or your doctor to
see how you are doing. They sign in on their own phone with their own account and a one-time
code you share with them, and they can then read the online records described above: your exercises,
medicines and progress. Family can only look.

**Your doctor also writes your plan:** your exercises, your medicines with their doses and times, and a
note. A plan they send starts on your phone by itself, takes the place of the one before it, and the app
tells you what changed. You agree to that when you accept or invite them as your doctor. The plan is kept
in your account with the doctor's name and account number, when it was sent, and whether your phone has
received it, which the doctor can see. Seeing how you are doing only works
while your records are being saved online, because what they see is that copy, as of the last time
your phone saved it.

A doctor can also ask to add you, using your email address or your ID. You then see their name, email and ID, and can
accept or decline. If you accept, they can see the same things as a doctor you invited, and your name
and email address. If you decline, they see only that you declined, beside the email address or ID they
searched for. Anybody can sign up as a doctor
and choose the name shown, so accept only somebody you know, whose ID matches the one they told you.
A doctor's name, email and ID are shown to the patients they ask.

You can cancel an unused invite, or remove a family member or doctor, at any time in
Settings → My doctor or Settings → Family, and removing them stops their access straight away: they can
no longer see your records or send a plan. The plan already on your phone stays. A copy of your progress is kept on their phone so
they can look while offline; signing out on their phone deletes that copy, but only removing
them from your phone ends the link itself. Nobody is linked unless you accept their request, or create a code and
share it, and the code stops working once it is used or expires.

## Sharing a report with your doctor

The app can make a PDF report of your progress, including how many steps your phone counted, and let you send it to somebody — by email, a
messaging app, or whatever you choose.

That is entirely your decision, made each time. Once you send it, the report is in the hands of
whatever app and service you sent it through, and this policy no longer covers it. The report is
kept temporarily on your phone and can be deleted from within the app.

## Other companies' software inside the app

Physio Saathi uses **Google MediaPipe** to find the position of your body in the camera picture.
That work happens on your phone.

**Honest disclosure:** MediaPipe includes a Google component that can send usage statistics about
the pose-detection feature to Google. Earlier versions of this app had no internet permission at
all, so it could not. Now that the app can go online, it can. We do not control what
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

**In Firebase:** until you delete it, which you can do from inside the app. For a patient, Settings →
Backup has two buttons:

- **Delete the backup** removes your saved records and keeps your account. Automatic saving is turned
  off with it, so they are not put straight back.
- **Delete the account** removes the account, its records, and its family and doctor links
  altogether. It asks for your password, or for Google, again.

Both are immediate and cannot be undone. Neither deletes anything on your phone. **Clearing your data
in the app is the other way round** — it clears the phone, signs you out, and leaves your account
online as it is, so if you want both gone, do both.

If you use the app as a doctor or a family member, **Delete the account** is under Log out on your own
screen. It removes your account, your name and ID, your links to patients and the requests you sent, and
the copies of patients' records on that phone. It is immediate and cannot be undone. Two things stay,
because they belong to the patient: a plan you sent, with your name and account number on it, and your
account number on an invite you used. They go when the patient deletes their account.

[ALSO PUT A WEB ADDRESS HERE WHERE SOMEBODY CAN ASK YOU TO
DELETE THEIR ACCOUNT WITHOUT INSTALLING THE APP. GOOGLE PLAY REQUIRES ONE.]

## Your rights

Depending on where you live, you may have the right to see a copy of your information, correct
it, delete it, or object to how it is used. You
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

Physio Saathi does not prescribe, diagnose or replace a physiotherapist. The exercises and
angles in it are general information. Your doctor or physiotherapist knows your case.
Stop if an exercise hurts, and ask them.

## Changes to this policy

If what the app collects changes, this policy changes with it, and the date at the top changes.
[SAY HOW YOU WILL TELL EXISTING USERS — IN THE APP, OR ON THE STORE LISTING.]
