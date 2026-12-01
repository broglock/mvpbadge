# Meet people and record talks: conversations the badge remembers

Date: 2026-12-01
Status: draft, for owner approval (builder check done)

## Intent

The owner networks at conferences, meeting many new people in short chats in loud halls. Saying
"meet my friend John" starts a conversation that belongs to John. The badge mostly listens and takes
notes, asks a question or two, and afterwards remembers John: who he is, what was said, what to follow
up on, and when they last talked. Later the owner can ask the badge about people ("what were the
names of the last three people I talked to?", "what did John say about his team?"), and a second
meeting with John picks up where the last one left off ("John! It's been about four months. How did
the Sentinel rollout go?"). On the phone, a People screen lists everyone, with notes and the full
dialog of every conversation.

## Goals

0. **A Settings switch, "Conversations and recordings"** (owner, 2026-12-01), off by default. It covers
   both meet mode and talk recordings. When off, "meet my
   friend..." is an ordinary question to the assistant and nothing is recorded or remembered. The
   people list in prompts, the People screen and the meet mode only act when it's on; turning it off
   keeps stored people (deleting them is a separate action on the People screen).
1. **Start a meeting by voice.** "Meet my friend John", "meet John", "this is John" (after the wake
   word, as today) starts a meet session for that person.
2. **Mostly listen.** During a meeting the badge does not answer each sentence. It speaks only:
   - at the start: a short greeting or one opening question; for a known person, it uses the memory
     and the time since they last met;
   - at most one or two times more, a single question at a natural pause (never over someone);
   - at the end, nothing, or a very short sign-off.
3. **Capture the whole dialog** for the length of the meeting, not one turn at a time, labelled "You"
   and the person's name, with timestamps.
4. **End cleanly** when the owner says a goodbye to the person ("nice meeting you, John", "see you,
   John", "bye John"), presses the badge side button, taps "Stop conversation" on the phone, or after
   a long silence.
4a. **Monitor on the phone** (owner, 2026-12-01). While a meeting runs, the phone shows it live: who
   it's with, how long it's been running, the transcript as it comes in (labelled You / the person),
   and a "Stop conversation" button that ends and saves the meeting.
5. **Write the memory.** After the meeting Claude writes a note for the person: who they are, company,
   role, what was talked about, follow-ups. It's merged into the person's existing note if they're
   already known.
6. **Know who's who.** People are stored by name plus a distinguishing detail (company or topic). When
   a name matches someone already stored, the badge checks: "Is this John from Contoso?" A yes adds
   the meeting to that John; a no creates a new John.
7. **Recall in any conversation.** Normal conversations (not just meetings) know the people list, so the
   owner can ask about people, the last few people met, or what someone said.
8. **Rough time since last met**, in spoken phrasing: "a few minutes", "about an hour", "a few hours",
   "yesterday", "a few days", "about two weeks", "about four months", "over a year".
9. **People screen on the phone.**
   - A list, newest first, showing name, company or detail, time since last met and number of meetings.
   - A person view with the summary note at the top, then every conversation as a full timestamped
     transcript.
   - Edit the name, detail and note (speech recognition mishears names); delete a person and
     everything about them; copy a note or a transcript.

10. **Record talks and sessions** (owner, 2026-12-01: "start a voice recording when I say lili/leeroy
   start/stop recording"; mostly talks and sessions). Details in "Recordings" below.

## Non-goals

- Telling the other person they're being recorded. The owner's call: "that's on me." The badge does
  not announce it.
- Recognising people by face or voice. Identity comes from the name the owner says plus the
  disambiguation question.
- Group conversations. A meet session is the owner and one other person.
- Exchanging contact details, LinkedIn, or syncing anywhere.
- Perfect transcripts. The transcript is what speech recognition caught.

## Anti-goals (would make it a failure even if it works)

- The badge talking over people or interrupting the conversation.
- Silently filing a meeting under the wrong person (two Johns merged).
- Losing a conversation. The raw transcript is saved before Claude is asked for anything, so a
  network or API failure never loses it.
- Audio leaving the phone. Audio is transcribed on the phone; only text goes to Claude.

## What exists today (relevant parts)

- `core/Conversation.kt` runs one session at a time as a turn loop: hear, then a matcher check
  (`EndMatcher`, `IntroMatcher` for "who are you"), then a Claude reply. History is kept only for the
  session and discarded when it ends. Nothing is remembered between sessions.
- Listening: in badge voice mode the badge mic is recorded per turn (`RealBadge.record`, which stops
  after 1 s of silence, and now takes a `silenceMs` parameter), boosted (`MicGain`), and transcribed
  on the phone by Whisper base.en (`PcmRecognizer`). In avatar mode the phone listens through Android
  speech recognition. Vosk wake words hold the phone mic while idle.
- `brain/ClaudeBrain.kt` streams a reply from a system prompt (`PersonaPrompts`) plus the history. No
  tool use.
- The API key is stored encrypted with an Android Keystore AES/GCM key (`KeystoreApiKeyStore`).
- The badge side button during a badge chat closes the chat; the app already turns that into
  "end the conversation".

## Mic test results (spike, 2026-12-01)

The owner wore the badge and spoke two lines; "John" was a PC voice at about arm's length (PC volume
was low). Both mics were recorded at once for 20 s and transcribed with Whisper.

| | Owner's voice | John's voice | Background |
|---|---|---|---|
| Badge mic | about 20 dB above background | at or near background | -83 dBFS |
| Phone mic | clearly above background | 6 to 10 dB above background | -68 dBFS |

- Badge transcript: "I am David. Nice to meet you." Nothing of John.
- Phone transcript: "Hi, I'm David Nastimichu. Hi David, I'm John Carter. I work at Contoso on
  Sentinel and we're rolling out next to your next border." Name, company and team right.
- The badge's mic stream starts about 2 s after it's requested.
- The phone mic is muted for the app (Android reports `silenced:true`) when the app's foreground
  service is not running.

Conclusions used in the design: the badge mic hears the owner, the phone mic hears the other person,
and comparing the two levels tells who is speaking.

## Approaches considered

Listening during a meeting:

1. Reuse today's turn-by-turn listening in a quiet "meet" mode. Cheapest, but it loses audio between
   turns and the end-of-speech detection may cut people off in noise.
2. Record continuously in back-to-back chunks, transcribe each chunk on the phone, and have Claude tidy
   the result into a dialog. Nothing is missed; it supports full dialog review.

Using memories afterwards:

- A. Give the assistant a compact people list in every conversation, plus the full note of anyone
  mentioned. Simple, covers every recall question described, scales to hundreds of people.
- B. Let Claude look people up through tool calls. More flexible, but the Claude connection has no
  tool use yet, and it adds cost and delay to every answer.

**Picked: 2 + A** (owner, 2026-12-01). The mic test refined approach 2: record **both mics at once**,
and label speakers by comparing levels rather than having Claude guess from context.

## Design

### Starting a meeting

- `MeetMatcher` (like `IntroMatcher`) recognises "meet my friend <name>", "meet <name>", "this is
  <name>", "say hi to <name>", with the same leading-word stripping. It extracts the name (one or two
  words).
- Matching people by name is case- and spelling-tolerant (Whisper writes "Jon"/"John").
  - No match: new person.
  - One or more matches: the badge asks "Is this John from Contoso?" (the most recent first), and
    the owner's yes/no is heard as a normal turn. No to every candidate creates a new person.
- Opening line (spoken through the normal speaking path, persona voice):
  - New person: a greeting plus at most one easy question, e.g. "Hi John, nice to meet you. What
    brings you to the conference?"
  - Known person: generated by Claude from the person's note and the time since they last met, e.g.
    "John! It's been about four months. How did the Sentinel rollout go?"

### Badge mode during a meeting (owner, 2026-12-01: "no need to be so concerned", builder's picks)

- With the badge connected, a meeting always uses the badge's chat screen, whatever the "Badge during
  conversations" setting, because the badge mic and speaker only work there. The avatar comes back
  when the meeting ends.
- The badge's chat screen shows a status only ("listening"), not the running transcript, so the other
  person can't read the conversation off the badge.
- With no badge connected, the meeting runs on the phone mic alone, and the phone speaks the opening
  line. Segments are labelled by Claude from context during the clean-up, marked as less certain.

### Listening during the meeting

- Wake words are paused for the whole meeting (they would hold the phone mic).
- Two recorders run at the same time for the length of the meeting:
  - Phone mic (`AudioRecord`, VOICE_RECOGNITION, 16 kHz mono), continuous.
  - Badge mic, through repeated badge recording sessions with silence detection off. Sessions start a
    little before the opening line is spoken, because the stream starts about 2 s late.
- Audio is cut into chunks (about 20 s, overlapping slightly so words at the edges aren't lost),
  transcribed on the phone with Whisper as the meeting goes, and kept as transcript segments with
  times.
- Speaker labels per segment: where the badge level is clearly above its background, the owner is
  speaking ("You"), and the badge segment's text is used. Where only the phone hears speech, it's the
  other person, and the phone segment's text is used. When both are unclear, the segment is labelled
  "unclear".
- Mid-meeting question: after a pause of several seconds with nobody speaking, at most one or two
  times per meeting, the badge may ask one short question, generated by Claude from what's been said
  so far. The badge speaking means its speaker is in use; recording continues and the badge's own
  voice is excluded from the transcript by time.

### Ending the meeting

- Ends on: a goodbye to the person by name or a common sign-off (heard in the owner's segments), the
  badge side button, or a long silence (no speech on either mic).
- The raw transcript segments are saved to the person's record immediately, before anything else.
- Then Claude gets the dialog (and the person's existing note, if any) and returns:
  - a cleaned dialog (fixing obvious recognition errors, keeping speaker labels);
  - an updated note: name, company, role, what was talked about, follow-ups, plus a one-line summary;
  - a suggested distinguishing detail (company or topic) if none is known yet.
- If that call fails, the raw transcript stays, and the summary is retried later (when the app is
  next idle, or from the People screen).

### Memory in normal conversations

- Every conversation's system prompt gets a compact people list, most recent first (about the 50 most
  recent people): name, detail, rough time since last met, number of meetings, one-line summary.
  "The last three people" is answered from the order.
- When a stored person's name appears in what the owner says, that person's full note and their most
  recent conversation summary are added to the prompt for that reply.
- Both personas share the same people memory: it's the owner's memory, not LiLi's or Leeroy's.

### Storage

- On the phone only, encrypted at rest with an Android Keystore key, the same approach as the API key.
- Per person: id, name, detail, note, one-line summary, created, last met, and a list of meetings.
  Each meeting has a start and end, a raw transcript (segments with speaker and time), a cleaned
  transcript, and its summary.
- Deleting a person removes everything about them.

### Meeting screen (phone, while a meeting runs)

Opens by itself when a meeting starts (if the app is in front; otherwise the ongoing notification
opens it), and closes back to where the owner was when the meeting ends.

```
Meeting with John Carter                  4:12
Contoso, Sentinel · listening
-----------------------------------------------
You:  Hi, I'm David, nice to meet you.
John: Hi David, I'm John Carter. I work at Contoso
      on the Sentinel team...
You:  Great, let's catch up tomorrow.
                                   (newest at bottom)
-----------------------------------------------
[        Stop conversation        ]
```

- The transcript fills in chunk by chunk as Whisper finishes each one (a few seconds behind).
- "Stop conversation" ends the meeting the same way the side button does: save, then summarise.
- The ongoing notification also gets a "Stop conversation" action while a meeting runs.

### People screen

Opened from the main page (each home style gets a "People" entry, like "Scan for trackers"), in the
same dark style as the scan screen.

```
People                                   [Done]
-----------------------------------------------
John Carter · Contoso, Sentinel      3 hours ago
  Rolling out XDR next quarter.        2 meetings
Priya Shah · Fabrikam                 yesterday
  ...
```

```
John Carter                        [Edit] [Copy]
Contoso, Sentinel team
Met 2 times · last 3 hours ago
Note: Works on Sentinel at Contoso; rolling out XDR next quarter.
      Follow up: send the SOAR playbook link.
-----------------------------------------------
Today 09:09 (2 min)
  You:  Hi, I'm David, nice to meet you.
  John: Hi David, I'm John Carter. I work at Contoso on the Sentinel team...
  [Copy transcript]
Earlier: 4 Aug 14:20 (5 min) ...
```

### Recordings (talks and sessions)

- **Start:** "LiLi, start recording" / "Leeroy, start recording", through the normal wake word and
  matcher (like `MeetMatcher`), when the switch is on. Not tied to a person.
- **Mic:** the phone mic only. The presenter is across the room, usually through a PA; the badge mic
  hears only the owner. The badge keeps showing the avatar (its chat screen is not needed).
- **No spoken confirmation** (it would interrupt a talk): the phone vibrates once on start and twice on
  stop, and the ongoing notification shows "Recording · mm:ss" with a "Stop recording" action.
- **Live screen:** the same screen as a meeting, titled "Recording", with the transcript filling in and
  a "Stop recording" button.
- **Stop:** "LiLi, stop recording" (found in the live transcript, so it lands a few seconds late; the
  command itself is trimmed from the transcript), the Stop button, the notification action, or the
  badge side button. A recording also stops by itself after a long maximum (builder's call, e.g. 3 h)
  or if storage runs low. No silence timeout: talks have pauses.
- **While recording,** the wake-word listener is paused (the phone mic is in use), so other voice
  commands wait until the recording ends.
- **Kept:** the audio, compressed (AAC or Opus, about 30 MB per hour; never raw WAV for long
  recordings), the timestamped transcript, and, after it ends, a Claude summary: a title, key points
  and takeaways. As with meetings, the raw transcript is saved before Claude is asked.
- **Where:** a "Recordings" section on the People screen (newest first: title, date, length). Opening
  one shows the summary, the transcript, a play button for the audio, and copy and delete.
- **Recall:** the prompt's memory includes the most recent recordings (title, date, one-line summary),
  so "what was that talk this morning about?" works. A recording's full summary is added when it's
  mentioned.

## Constraints

- The phone mic only works for the app while its foreground (microphone) service is running, which
  it normally is once the app has been opened.
- The badge speaker connects only while the badge's chat screen is open (badge voice mode), and the
  badge mic stream starts about 2 s late.
- Whisper base.en on the Pixel transcribes a 20 s chunk in about 2 s, so transcription can keep up
  during the meeting.
- Battery: two recorders plus transcription for several minutes per meeting, and the phone mic plus
  transcription for up to an hour or more per talk.
- Whisper works on chunks of up to 30 s; an hour-long talk is about 180 chunks, transcribed as it
  goes. A long transcript (an hour is roughly 10,000 words) fits in one Claude call for the summary.

## Smaller decisions (builder's calls)

- An unclear or missing answer to "Is this John from Contoso?" is asked once more, then becomes a new
  person.
- Only the owner's speech (badge mic) counts as that answer.
- The badge side button ends and saves the meeting; it never discards it.
- Phone placement is not a gate: the build doesn't wait on a pocket-plus-noise test; it's a known risk
  to re-test once meet mode works.

## Known risks

- **Noise.** The quiet-room test had the PC voice turned low and still worked, but a loud hall was
  not tested. Re-test in noise once meet mode exists; if John's lines degrade badly, consider holding
  the phone or a phone mic placement hint.
- **Badge session length.** Back-to-back badge recording sessions each start about 2 s late, so the
  badge track has gaps at chunk boundaries. The phone track has no gaps, so text is not lost, but
  speaker labelling is weaker in those gaps.

## Left to the builder

- Chunk length and overlap, level thresholds for speaker labelling, the long-silence timeout that
  ends a meeting, and the pause length that allows a mid-meeting question.
- The exact phrases `MeetMatcher` and the goodbye detection accept.
- The storage format and file layout, and how the people list is trimmed to fit the prompt.
- The People screen's exact layout within the scan screen's dark style.
- How the relative-time phrasing is bucketed, within the examples in goal 8.
