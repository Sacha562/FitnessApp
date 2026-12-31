# Train together: design

Status: decided on 2026-12-30 (D170-D174 in [`DECISIONS.md`](DECISIONS.md)) and built in the steps of section 10. Released on
2026-12-31 (app 0.0.321), tested between two accounts on a local server. Not tried yet: two real phones, and a push message
that goes through Google. The screens were chosen from three drafts and are in `UX.md` section 28. When a part is built, its exact
rules move to the document that owns them (`ALGORITHMS_PLANNING.md`, `DATA_MODEL.md`, `UX.md`, `ANDROID.md`), and this file
keeps the overview and the reasons.

## 1. What it does

You tap "With a friend", pick your friend, a day, a time and a length, and tick what you would like to train. Your friend's
phone shows the invite within seconds. They say yes, or answer with another time or length, and you confirm that with one
tap. From then on both apps show the same visit, each has it in its own calendar, and each plans the rest of the week
around it.

The app makes one plan for the two of you. Most of it is the same exercise at the same time, taking turns. Where that does
not work, you stand at the same equipment with two different exercises, or close to each other. In the gym each of you logs
on your own phone and sees where the other is.

Nothing else changes. Loads, reps, rest times, records and safety rules stay per person, and your session is saved as an
ordinary session of your own.

## 2. Friends

Settings gets a Friends page with your friends and "Add a friend". That shows a code of eight characters and the same code
as a QR code. The other person types it, or scans it with the button next to it. The page notices when the code is used
and says who it was.

- A code works once and expires after 24 hours. Making a new one ends the old one. The characters leave out look-alikes
  (0 and O, 1, I and L).
- Nobody can be looked up by name or email, and a wrong code gives the same answer whether it never existed or has expired.
- After ten wrong codes in an hour the server refuses more for an hour. You can have up to 50 friends.
- The first time, the app asks for the name your friend will see, because an account does not need a name today.
- Removing a friend ends the friendship on both sides and cancels the visits of the two, which also leave your calendar. Sessions
  you already did stay in your history. In your friend's calendar a coming visit becomes a session of their own.
- Friends need an account. In a local-only app (D152) the page explains that and offers to create one.

## 3. Agreeing on a visit

A visit has terms (day, start time, length) and stands as soon as both have said yes to the same terms. Every proposal is
a new version of the terms, made by one of the two. The proposer's yes is included; the other's yes makes it definite.

| Situation | What happens |
|---|---|
| The friend accepts | The visit is agreed. Both apps make the plan and put the visit in the calendar. |
| The friend wants another time or length | They send a new proposal. The inviter confirms it with one tap, or answers again. |
| Someone wants a change after both agreed | The agreed terms stand until the other accepts the new ones. The other can also keep them as they are. |
| The two ask each other for the same day | The first invite counts. The other person sees it and answers it. |
| Both propose at the same moment | The server takes the first. The other app shows that proposal and asks again. |
| The friend says no, or half an hour after the start time there is no answer | The invite closes. The inviter can keep the time as an own session. |
| Someone cancels after both agreed | The other gets a message and keeps the time as an ordinary session, planned for them alone. It leaves the calendar of the one who cancelled. |

**Wishes.** Each of the two ticks the parts they would like, separately from the terms, and can change that until the
start. A wish is a vote, not a condition. When a part is left out, the plan says so. The reason is only given for your own
side ("your back trained yesterday"). About the friend's side it says that the part did not fit the two of you, because
the real reason is private.

**A person with a challenge session that day** cannot agree to less time than that session takes. The app says how long it
takes and offers another session instead (section 5).

**Days that cannot be chosen** are a test day, the rest day before a test, and a day with another joint visit. The app gives
the reason. A gym session the app had planned for that day makes room for the visit; an event you wrote yourself stays.

**What a phone sends** for the plan (section 8.2) goes out only for terms its own user asked for or said yes to, and never
because an invite arrived.

## 4. How the app picks the exercises

The exact rules are in `ALGORITHMS_PLANNING.md` section 27.

### 4.1 Closeness

Every pair of exercises done at the same time has one of four levels:

1. **Same**: the same exercise with the same number of sets, taking turns or side by side.
2. **Same equipment**: two exercises that use the same station, such as a triceps pushdown and a cable crunch.
3. **Near**: equipment in the same area of the gym, or an exercise that needs no equipment and can be done anywhere.
4. **Apart**: anything else.

Barbells, dumbbells and benches do not make two exercises "same equipment", because they are not one place.

### 4.2 What the plan maximises

The score of a plan is the value of the session for each of you, plus a bonus for closeness, plus a bonus for the wishes:

`J(you) / norm(you) + J(friend) / norm(friend) + W · Σ level · like · share of the time + votes - waiting and order`

`J` is the value the session builder already uses (SEL-1), with each person's own needs, recovery, likes and rest times.
`norm` makes two people comparable, so that the one with more to train does not decide everything. `like` favours a shared
exercise that both like. `W` is 3, which is the "together first" that was chosen: closeness usually wins over value.

**A wish** works in three ways. What you asked for counts as due, even when your week plan has done enough of it, as long as
your weekly maximum allows more. The parts you did not ask for count for a quarter of what they would otherwise count for
you. And the plan earns the full bonus when at least half of your sets outside core are what you asked for. When both of you
asked for something, the app first tries sessions that train nothing else.

### 4.3 What it never does

- It never uses an exercise one of you set to "never", and never picks a disliked exercise as the shared one.
- It never trains a muscle directly that is still recovering, for either of you.
- It never trains a muscle group that one of you skips, except together with a group that person does train (D99).
- It never gives someone a pull-up, a dip, a hang from the bar or another exercise with the full bodyweight unless that person
  has logged it before.
- It leaves out exercises that load a joint with reported pain, and everything the pain protocol or a challenge forbids.
- It avoids a plan that gives one of you less than half of what your own best session would give.

### 4.4 Time on a shared station

Two people on one station take turns. A round takes both sets plus two change-overs, or one person's set and rest when that
is longer. A change-over is short on a pin or cable station and longer when plates have to change. Dumbbells and benches
are used side by side, so they cost no extra time. The whole plan fits the agreed length for both.

Beside a challenge session that stays, the turns are worked out set by set, because its rests are its own. In a long rest the
friend fits in two sets. When two sets are in each other's way, the one who loses less time waits. That can be the person whose
challenge it is: their rest then lasts until the friend's set is done, and the plan counts it.

### 4.5 Results

The finished module planned the five visits that the first and second user had made at the same time in November and
December, with the needs, recovery and preferences of that moment, and the result was compared with what they had really
done. "Value" is the share of the best session for that person alone. The prototype on which `W` was chosen gave nearly the
same: 90 % of the time the same exercise, and 63 % and 69 % of the value.

**Both free**

| Visit | Same exercise | Same equipment | Near | Value, first user | Value, second user |
|---|---|---|---|---|---|
| 1 | 90 % | 0 % | 10 % | 88 % | 53 % |
| 2 | 80 % | 13 % | 7 % | 69 % | 83 % |
| 3 | 94 % | 0 % | 6 % | 81 % | 69 % |
| 4 | 85 % (really: 56 %) | 15 % (really: 26 %) | 0 % | 58 % | 90 % |
| 5 | 87 % | 13 % | 0 % | 70 % | 79 % |
| Average | 87 % | 8 % | 5 % | 73 % | 75 % |

Visit 4 is the only one that was not on a challenge day, so only there a comparison with reality makes sense.

**First user keeps the challenge session**

| Visit | Same exercise | Same equipment | Near | Apart | Really same or same equipment | Value, second user |
|---|---|---|---|---|---|---|
| 1 | 50 % | 28 % | 4 % | 19 % | 11 % | 76 % |
| 2 | 15 % | 16 % | 28 % | 42 % | 9 % | 100 % |
| 3 | 12 % | 11 % | 33 % | 44 % | 9 % | 89 % |
| 5 | 12 % | 7 % | 38 % | 43 % | 17 % | 93 % |
| Average | 22 % | 16 % | 26 % | 37 % | 12 % | 90 % |

The challenge session lasted 0 to 1.4 minutes longer in these plans than it had, because the second user was on the same
station. In visits that last longer than the challenge session, the add-on is shared as well: with 15 or 30 minutes more, a
third of all time is the same exercise.

**With a wish.** When only one of the two asks for legs, push or pull, that part gets on average half to two thirds of their
time outside core (36 to 81 % in single visits), and the other keeps on average 56 to 82 % of their value. When both ask for
the same part, they train only that and core.

**How strict "together first" is** is one number, and it can be changed later without new code:

| `W` | Same exercise | Average value kept |
|---|---|---|
| 1 | 76 % | 83 % |
| 2 | 86 % | 75 % |
| 3 (chosen) | 87 % | 74 % |

**What these results do not show.** They are from one pair of people and five visits, and the settings were chosen on the same
visits. The areas of the gym are assumed (section 9). Two challenge sessions at once were only tried with made-up people. A
plan takes 0.1 to 1.2 seconds on the development PC and has not been timed on a phone.

## 5. A challenge session on that day

The challenge session keeps its exercises, sets, order and rest times, and the friend's exercises are laid along it. Only
where the two take turns on one station, a rest can last a little longer (4.4). The app looks at each moment for what suits
the friend there: the same exercise, else one on the same equipment, else one nearby. The friend may wait up to four minutes
when that means sharing a station. The add-on after the challenge session is planned for both of you.

The person whose challenge it is can switch to "Another session". The page says how much of the time you would do together
with the other choice, and what happens to the challenge session: it moves to another day this week when the challenge's rules
allow it, and otherwise it is dropped for this week. The app never makes that choice by itself, and the friend only sees the
result.

When both have a challenge session, both stay as they are and start together, and only the add-ons are planned together.

## 6. In the gym

- **Fixed at the start.** Until the first of you taps Start, the plan follows changes: another session logged in between, a
  changed preference, a new wish. From then on it is fixed.
- **Progress.** Your live screen shows the exercise and set your friend is on, and whether they are resting. The app
  asks for this every five seconds while the screen is on, and not at all when it is off.
- **Swap or skip.** When your friend swaps or skips an exercise that you still have to do, you are asked whether to do the
  same, in your next rest. The app offers the same exercise if it is allowed for you, else one on the same equipment. Keeping
  yours changes nothing. Your friend is told only after the Undo of a swap or skip has gone, so a wrong tap stays with you.
  With the screen off the question arrives as a notification (section 7).
- **Pain.** The pain protocol works as always and only on your own side. Your friend sees the other exercise, not the reason.
- **No connection.** The plan is stored on both phones. Both continue alone, and the friend's line says since when it is
  not up to date.
- **One of you is late or stops.** Each session starts and ends on its own.

## 7. Push messages

### 7.1 On the phone

The app has one Firebase library, `firebase-messaging`, without Analytics. It is started in code with the values from
`local.properties`, and only while the user has a friend or a code that somebody can still use. Before that the app does not
contact Google, and afterwards it takes the registration back. It registers with the newer Firebase Installation ID, because
Google is phasing out the older registration tokens.

A message holds a kind and the id of the visit. The app then fetches the visit with its own sign-in and writes the notification
itself, in the channel "Friends". It tells each step of the friend once, and nothing about a visit that is on the screen. So a
message that comes late or twice, or after somebody else has signed in, shows nothing. The texts are in `UX.md` 28.8, and how it
works is in `ANDROID.md` 9.10.

### 7.2 On the server

The app first saves its change, then sends what the joint plan needs from it, and then calls the Edge Function `visit-push` with
the id of the visit. The function writes that request into the database with the caller's own sign-in. There a trigger checks
that the caller takes part in that visit, finds the other person and limits how often one visit can send. Then the function
looks up that person's phones, sends the message to Google and deletes registrations that Google reports as gone
(`DATA_MODEL.md` 9.10.5).

It exists on the dedicated project only. On the old project, when sending fails, and on a phone without Google Play services, the
news shows when the app is opened. The app also looks for itself every six hours and then posts the same notifications.

### 7.3 The Firebase project

Done on 2026-12-31. These steps are only needed again for another project, and step 4 alone for a new key:

1. Create a project at [console.firebase.google.com](https://console.firebase.google.com). Google Analytics can stay off.
2. Add an Android app with the package name `dev.fitnessapp`. Skip the steps about adding files to the code.
3. Put the project id, app id and API key from its settings page in `local.properties`, as `firebase.projectId`,
   `firebase.appId` (each `:` written as `\:`) and `firebase.apiKey`. Google does not treat these as secrets, but the
   repository is public, so they stay out of it. A build without them works without push messages.
4. Make a service account in the Google Cloud console of that project (IAM & Admin, Service Accounts) with only the role
   "Firebase Cloud Messaging API Admin", and a JSON key for it. This file is a secret. Open the dedicated project in Supabase,
   go to Edge Functions, Secrets, and paste its content there as `FCM_SERVICE_ACCOUNT`. Do not put it in the project folder and
   do not paste it in a chat. Then delete the file, and the old key when there was one.

The Edge Function itself is deployed with the release (`supabase/bootstrap/README.md`).

### 7.4 QR codes

The code is read with Google's code scanner, which runs inside Google Play services and needs no camera permission from the
app. It has to download once. When it is not available, typing the code always works. The QR code itself is drawn with the
ZXing core library.

## 8. Data and server

### 8.1 Tables

All in schema `fitness`, with row level security for the two people involved, nothing for `anon`, and no callable functions.
The columns, steps and refusals are in `DATA_MODEL.md` 9.10.

| Table | Content | Who can read | Kept |
|---|---|---|---|
| `friend_codes` | Your open code and when it expires | You | Until used or expired |
| `friend_code_uses` | A code you entered and its result | You | One day |
| `friends` | Who your friends are and the name they gave | You (each side has its own row) | Until removed |
| `visits` | The two people, the agreed day, time and length, and the state | Both | Until the friendship or an account ends |
| `visit_actions` | Every step: invite, other proposal, yes, no | Both | With the visit |
| `visit_inputs` | What section 8.2 lists, per person | Both phones, never shown | Deleted when one of you starts, unreadable a day after the start time (or that of a change that still waits) |
| `visit_plans` | The plan and its version | Both | With the visit |
| `visit_progress` | Exercise, set and state per person | Both | Deleted when both are done, or by the next step of anybody a day later |
| `visit_changes` | Swaps and skips, and the answer | Both | Same |
| `push_registrations` | Google's id for each of your phones | You and the Edge Function | Until sign-out, or until there is no friend or open code any more; at most 270 days |
| `visit_pushes` | That the other person was to be told about a visit, and when | The one who asked | Two days |

Everything a person does is one insert, and a trigger in `fitness_private` applies it or refuses it. Entering a code is an
insert into `friend_code_uses`: a trigger looks the code up, makes the friendship and writes the result in that row, and the app
reads it afterwards. That keeps the rule that nothing in the exposed schemas can be called as a function, and it counts wrong
codes. Somebody who builds their own requests can make one fail, and then it does not count, but such a request does not say
either whether its code was good.

These tables are not part of the outbox sync. An invite only makes sense with a connection, and the rows belong to two
people, while the sync is built on rows of one person. The phone keeps a copy of agreed visits and their plan in Room, so
the gym works without a connection.

### 8.2 What the phones exchange

For one visit each phone sends what the plan needs: the goal per muscle group (improve, maintain or skip) and how much each
still needs per kind of session, the list of exercises that are possible that day with a number for how well each suits and
which of them are regular ones now, how long that person rests and takes to change over, the wish, the parts their week plan
has that day, the kinds of work the day rules out, and the challenge session with its exercises, sets and times when there is
one: how long each exercise, one set of it and the rest after a set take.

Each phone applies its own user's rules first. An exercise that is missing from the list for pain, for "never", for recovery
or because it is too heavy is simply not there, without a reason. Weights, reps, records, bodyweight and the history itself
are not in it. The length of a set does tell somebody who knows the app's rule for times about how many reps it has.

The app never shows any of this. Someone who takes their own phone apart could read it for the time it exists. That is the
price of making the plan on the phones instead of on a server, and it is why the data is deleted as soon as one of you starts.

### 8.3 Who makes the plan

Either phone can, because both have both inputs and the module gives the same result on both. The phone that sees that the
plan is older than the inputs or the terms makes a new one and saves it with the next version number. When both do so at the
same time, the server keeps the first and the second phone reloads it. The server also refuses a plan that was made from
something either of you has changed since.

### 8.4 The rest of the app

- The visit is written to each calendar as the app's own event, at exactly the agreed time and with that person's exercises.
  A challenge session that stays moves its own event there instead (`ANDROID.md` 16.7).
- The week planner treats an agreed visit as a fixed event, also when no calendar is connected, and counts the sets of the
  joint plan on that day (`ALGORITHMS_PLANNING.md` 8.4).
- Each phone checks its own user's half of a plan before it uses it, because the other phone may have made it
  (`ALGORITHMS_PLANNING.md` 27.9).
- Starting it makes an ordinary session. The recommendation snapshot also stores the joint plan and its version, so a review
  can see what was planned. It cannot compute the plan again, because the friend's needs and likes are deleted.
- Entry points: "Change" on Today, a day in the Plan tab, and Friends in Settings.

## 9. Choices made for you

These follow from the answers but were not asked. Each can be changed.

| Choice | Default | Why |
|---|---|---|
| Areas of the gym | Free weights with Smith machine and benches; cables, pulldown, row and pull-up bars; leg machines; upper-body machines | Assumed for a Basic-Fit, and roughly right for yours (asked on 2026-12-30). It only decides what counts as near. |
| Lower limit per person | Half the value of the own best session | Without it, some plans with a higher `W` gave one person almost nothing. |
| Which gym counts | The inviter's equipment list | You train in one gym, and two lists would only remove exercises. |
| Exercises with the full bodyweight | Only when logged before | The app cannot make them lighter, and it does not know whether a new person can do them. |
| Who waits on a shared station | The one who loses less time, also when that is the person with the challenge session | A friend who always waited would lose exercises to save seconds of rest. In the replayed visits it cost the challenge session at most 1.4 minutes. |
| Session type | The same for both, unless that leaves one without a session | It gives the most shared exercises. |
| Names | Asked when the first friend is added | An account has no name by default. |

## 10. Build steps

Each step ends with something that works and is tested on its own.

1. **Matching.** Module `together` in `:algo`, its constants in a new params version, fixed examples as tests, a replay
   command in `:sim`, and a timing on a phone. Done when the results of 4.5 hold and a plan is ready within two seconds on
   the older of the two phones. **Built on 2026-12-30, not yet timed on a phone.**
2. **Server.** One migration with the tables of 8.1, and tests that a third account can read, change or guess nothing.
   **Built and tested on a local server on 2026-12-30, on the two real projects since 2026-12-31 (migrations 103, 104, 105 and
   107).**
3. **Friends.** Friends page, code, QR code, names. Done when two phones become friends on the real server. **Built on
   2026-12-30 and tested between accounts on the local server, not yet between two phones (the scanner only works on a real
   one).**
4. **Visits.** Invite, answer, wishes, the joint plan on Today and in Plan, calendar and week planner. From here you can
   train together; news arrives when the app opens. **Built on 2026-12-30 and 31, and tested between two accounts on the local
   server, not yet between two phones.**
5. **Push.** The Edge Function and Firebase (7.3). **Built on 2026-12-31 and deployed that day. The function is tested against
   the local server and the app with a stand-in for Google; no message has gone through Google yet.**
6. **In the gym.** Progress, swaps and skips. **Built on 2026-12-31, before the push messages, and tested between two accounts
   on the local server, not yet between two phones.**
