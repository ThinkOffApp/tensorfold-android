# Dreamworld maker: one wish in, one picture book out
An experiment, in debug builds only (the APK in Releases is one). The person types one wish and gets a finished six-page book in the book player.
A book is about 11 minutes of drawing (72 s, then 5 x 114 s) and 2 to 3 minutes of sound. With the story voice on the phone
(English books only) its narration is recorded too; how long that takes on a phone was not measured when this was written.
## Decisions
- One story in the making at a time, in one folder. A finished file on disk IS the progress; nothing else counts pages.
- One worker thread runs the steps in order. One media process at a time does one job and is killed.
- Stop means: end the chat run, or unbind the media process, which kills it. Results only appear by rename, so a kill
  never leaves a half picture under its final name. No cancel message is needed. The flag is checked before every step.
- New classes live in `app/src/debug/java`, also the pure ones: `scripts/test-tools.sh` gets that folder in its first
  `-sourcepath`. Main changes only where the picture process must change; `ImageService.onBind` stays null in release.
- Not built: several drafts, editing, a queue, a sound download screen.
## Classes: pure Java (debug source set, host tested)
`StoryPrompt` - all text for the models, nothing else, so it can be replaced as one file.
- `static String system(boolean bedtime)`; `static String user(String wish, List<String> leaveOut)` (words of the wish that a
  bedtime story must not hold); `static String again(String first, String answer, String problem)` for the second request
- `static final String PICTURE_END` = "A clean picture without any writing, letters, signature or watermark."
- Never "children's book": next to a word like "bath" ImageSafety then refuses innocent pages.

`StoryRules` - word rules in English, Finnish and German, on top of ImageSafety and AudioSafety, which allow
lightning, a campfire at a tent and slamming doors.
- `static boolean bedtime(String wish)`: true unless the wish says it is for adults and names no child who listens and no
  bedtime. "For adults about a girl" is for adults.
- `static String wish(String wish)`: null or the text to show (empty, over 500 characters, refused).
- `static ImageSafety.Result told(String text)`: ImageSafety for a wish, a title and narrations, where a bath, the sauna or
  "in bed with her teddy bear" are fine. Pictures always get the whole ImageSafety.
- `static boolean camping(String text)`: asked about the wish and the whole book. Then no page may hold any flame or candle.
- `static List<String> scenes(String text, boolean camping)`: every forbidden word: death, injury, weapons, lost or left
  alone, campfire or open fire, lightning. "Lost a mitten" and "neither could have done it alone" are allowed. Other
  languages than these three have no word lists: only their pictures and sounds, which are in English, are checked.
- `static boolean calm(String cue)`: false for anything loud or frightening. A dropped cue costs nothing, so it is strict.

`StoryLanguage` - tells English, Finnish and German by their small words, or says nothing: `wanted(wish)`, `guess(text, least)`,
`english(text, sentence)`, `foreign(text)` (letters of another alphabet).

`StoryChat` - `static String write(...)`: one whole answer. Two errors of the engine end it. The chat screen's own Stop, which
ends every run of the app, only makes it start again.

`StoryPlan` - the validated plan. Fields `title, language, style, List<String> characters, List<Page> pages`;
`Page { String narration, picture, sound; }`.
- `static StoryPlan parse(String answer, String wish) throws Problem`. `Problem.getMessage()` names up to six mistakes in exact
  English sentences for the model, e.g. "Page 3 has no picture." `Problem.word` is the first word that does not suit a
  bedtime story, for the person, or null.
- A picture or look that ImageSafety refuses beside a child only for a word is told in other words ("small wooden hut" for
  "sauna"), and then checked again.
- `JSONObject json()`; `String picturePrompt(int page)` = picture + all characters + style + `PICTURE_END`
- `int soundPage(int page)`: first page with the same cue (case ignored), or 0. That page's file is shared.
- `String book(Predicate<Integer> hasSound)`: StoryBook's book.json; a page without its file gets no `sound` field.

`StoryDraft` - the folder `files/dream/`. Outside `books/` and `pictures/`, which other code empties.
- `StoryDraft(File filesDir)`, `boolean exists()`, `String wish()`, `StoryPlan plan()` (null before it is written)
- `void begin(String wish)`, `void plan(StoryPlan p)`, `boolean running()`, `void running(boolean on)`, `void delete()`
- `File picture(int page)`, `File sound(int page)`, `int pictures()` (how many are finished)
- `void clean()`: removes `drawing-*`, `rendering-*`, `looping-*`, `*.tmp` and empty media files. `String save()`: see Finishing.
- `boolean resume()`: after a kill, whether to go on unasked. Not twice without a new file in between: a step that closes the
  app would otherwise close it each time Dreamworld is opened. After that no, the draft counts as stopped.
- `void stopped()`: Stop is on the disk at once, as the empty file `stopped`, since the step at work may take a while to end and
  the app may be closed before. `begin()` and `running(...)` remove it.
- `boolean saving()`: book.json is there, so a killed save is finished first and nothing is made any more.

`StorySound` - `static boolean good(File wav)`: false when silent or one level (RMS around its mean under 0.0005), constant
(over half the samples equal the one before and louder than 0.01) or clipped (over 2% within 0.02% of its own peak). It
holds for the raw clip and for the quieter loop: AudioService asks it about the raw one, StoryMaker about the finished one.

`StoryVoice` - what the recorded voice reads: `speaks(language)` (English only, as its makers say), `spoken(text)` (no quotation
marks and brackets, numbers as words, also with a sign or unit: "7:30pm", "$5", "20°C", "1980s", "1/2", "5km"; a mark at the end), `parts(text)` (whole sentences, up to 280 characters in one go),
`wanted(StoryBook)`, and `Reading`: the texts of one book, 0 is the title, and the file of each recording.

`VoiceTake` - `fault(take, text)`: silence, constant or clipped sound, less than 0.045 s of speech for each letter, too long for its words, a pause over
2.5 s. The limits come from 66 real takes (in the class). About half a page missing is mostly noticed, a sentence or a word is not. `polish(take)`: without the silence around it, the same level on every page.

`VoiceJob` - one text into one file: each part, once more with the next seed when its check fails, then the finished file by rename.

`StoryMaker` - the order of the steps, retries and Stop.
- `StoryMaker(StoryDraft draft, Phone phone, Listener listener)`, `Result run()` (worker), `void stop()` (any thread)
  `Result { String book, error, note; }`, `Listener { void progress(String text, int done, int total); }`
- `interface Phone` throws IOException with a text for people when nothing more can be done:
  `void check(boolean needsPlan)`, `void begin()` (takes the engine), `String chat(String system, String user)`,
  `void unload()`, `void picture(int page, String prompt, long seed, Listener l)`, `boolean hasSound()`,
  `void sound(int page, String cue, long seed)`, `void stop()`, `void end()` (gives the engine back).
  Media calls return nothing: the maker looks for the finished file. `stop()` counts for calls that start after it too.
  An IOException from `sound` ends the sounds, not the book. A Result with neither book nor error was stopped: see `note`.
- `boolean hasVoice()`, `void voice(Reading reading, int n, long seed, Listener l)`: after the sounds, the title and each page. A
  page that fails is read by the phone's own voice. After two in a row, or a process that does not close, no other is tried.
  Once the voice has begun, Stop and every error end only the voice: the book goes on the shelf with what is recorded.
- With a `Reading` in place of a draft it records the voice of a book on the shelf. Then the Result always has the book.
## Classes: thin Android layer
- `StoryPhone implements StoryMaker.Phone`, a new one per run. Holds ONE `EngineRuns.Exclusive` from `begin()` to `end()`.
  `begin()` tries `tryExclusive()` for 10 s. `chat()` runs `EngineSetup.apply(app, fastModeOn(app), 2048)` inside the turn,
  keeps only the latest callback text (each holds the whole answer) and uses it only if `generate` returned true (StoryChat).
  `end()` keeps the engine for as long as a media process is still listed, and waits for it on a thread of its own.
- `StoryMedia` - `void run(Class<?> service, String process, int what, Bundle data, long limitMs, Listener l) throws IOException`
  blocks the worker: bind (15 s), send, wait for FINISHED, death, Stop or the limit, unbind, wait until Android no longer lists
  the process. After 3 s it kills the process by its number, after 10 s it throws. `gone(process)` is also called when the
  engine was taken, for a process that a killed app has left, and before the engine is given back.
- `StoryService` - foreground service, type `specialUse` like ServerModeService (no daily limit), START_NOT_STICKY,
  partial wake lock of at most 60 minutes, notification with progress and Stop. Statics for the screen, main thread only:
  `start(Context, String wish)` (null = continue), `stop()`, `running()`, `text()`, `done()`, `total()`, `takeResult(Context)`,
  `show(Runnable)` and `hide(Runnable)` for the visible screen. All its notifications are silent. It asks for no permission:
  without the one for notifications it works too, but the person sees the finished book only in the app.
- `StoryActivity` - text field with a view id (kept on rotation), "Make my book", then progress and Stop. Holds no work.
  An error before there is a plan shows the wish again to be changed; with a plan it shows "Continue" and "Discard".
- `BookLook` - paper, colours and buttons, used by both screens.
- `AudioService` - process `:audiogen`, a copy of ImageService's shape: one RENDER per process, STEP, FINISHED, kills itself
  in onUnbind. Its `AudioJob.Engine` calls AudioNative and returns an error if `StorySound.good(raw)` is false. Backend "cpu"
  always, kind sfx, 10 s, `LoopMode.BEDTIME`. Checks the cue again (`AudioRequest.forStoryCue`, with the draft's wish for the
  bedtime rules), builds the path itself. `static Model model(Context)`: null also when the build has no liblfaudio.so.
- `VoiceService` - process `:voicegen`, the same shape: one RECORD per process. The Bundle has the page, the seed and the id of a
  finished book, or none for the draft; text and path come from the book itself. Only here is `CaramelNative` ever touched, so
  a build without libcaramel_jni.so, or an old phone, never loads it. `adb logcat -s StoryVoice` tells the seconds of each page.
- `VoiceModels` (main) - the files (caramel-2.manifest.json, 1.4 GB, Apache 2.0), voice female, tone thinking, 32 steps, and who
  is offered it: a build with the library, Android 10 or newer, and as much memory as an 8 GB phone reports.
  `VoiceModelPicker` (main): Settings → Model → Story voice, with size, licence, download, pause and delete.
## Changes to existing classes
- `ImageFiles`: `static File story(File files, int page)` = `files/dream/page<1-6>.png`, else null. `STORY_PROMPT` = 1200.
- `ImageJob.draw`: new overload with `File ref`, passed to `ImageNative.generate(..., outPng, refPng, progress)`.
- `ImageService`: when the Bundle has `page`, use `scene` instead of `line` (ImageRequest.parse returns null for plain scenes),
  check it with ImageSafety and a limit of 1200 characters, build output and reference paths itself: all pages need
  `page0.png`, the characters by themselves on a plain background (with page 1 as the reference its poses came back on every page). The client sends no path. The model is always `ImageModels.KLEIN`, not the person's choice.
- `StoryBook`: optional `voice` of a page and `titleVoice` of the book. `addVoices(files, id)` writes the recordings that lie in the
  folder of a saved book into its book.json, before the first and after each page. When the book uses the name `voice1.wav` for something else, the recording is `voice1_2.wav`. The folder keeps its name, so it stays the same book.
- `ImageNative` in `src/imagePreview`, `src/noImage` and `tests/host-image`: the same overload, or those builds break.
- `BookActivity`: button "New story"; opens intent extra `book` in onCreate (saved state wins) and onNewIntent; when newly
  opened it goes on to StoryActivity if a story is running, has just ended or was cut off, and when Android brings it back if one was cut off; calls `FrontMemory.install(getApplication(), false)` like the chat screen.
- Debug manifest: StoryActivity (adjustResize), StoryService (specialUse and its property), AudioService. No new permission.
## State file: files/dream/draft.json (written to .tmp, synced, renamed)
`{"version":1,"wish":"...","running":true,"plan":null}` - `plan` becomes the object below as soon as it is valid.
- `running` is true from the button until success, Stop or an error. True with no service running = the process died:
  StoryActivity continues by itself, once per finished file (`resumed` = how many there were). `speaking`: the voice had begun. Killed twice at the same recording, it goes on once more
  with `silent`: the book gets ready without the rest of its voice. False = it shows how much is ready, with "Continue" and "Discard".
- Finished work is `page1.png` to `page6.png`, `sound<page>.wav` and `voice0.wav` (the title) to `voice6.wav`. They are never made again. Seeds are not kept.
- An unreadable draft.json counts as no draft. A saved plan goes through the same `parse`.
## Plan JSON
Limits: title 80, 1 to 3 characters of 200, style 160, exactly 6 pages, narration 400, picture 320, sound 120. So every
picture prompt fits in 1200. Language: a valid tag whose language part has 2 or 3 letters ("English" is refused).
```json
{"title":"Miso and Pip Hear the Rain","language":"en",
 "characters":["Miso is a small grey tabby cat with green eyes and a yellow raincoat.", "Pip is a round orange cat with a white chest and a blue knitted scarf."],
 "style":"Soft watercolour picture, warm muted colours, gentle evening light, rounded shapes.",
 "pages":[
 {"narration":"Miso and Pip put up their little tent by the lake. The first raindrops tickled their ears.", "picture":"The two cats put up a small green tent beside a calm lake under grey clouds.","sound":"light rain on leaves"},
 {"narration":"Inside, it was dry and cosy. Pip counted the drops on the roof.", "picture":"The two cats sit inside the green tent and look up at the roof, a small lamp glows.","sound":"soft rain on a tent"},
 {"narration":"Then Pip looked around. Where was his blue cushion?", "picture":"The orange cat looks under a blanket in the tent, the grey cat watches kindly.","sound":"soft rain on a tent"},
 {"narration":"Miso lifted the blanket. The cushion had been under her all along, and they both giggled.", "picture":"The grey cat holds up a small blue cushion, the orange cat smiles.","sound":"soft rain on a tent"},
 {"narration":"They shared warm milk and listened. The rain was singing more and more softly.", "picture":"The two cats drink from small cups in the tent, rain runs down the open door.","sound":"slow water drops"},
 {"narration":"Miso yawned. Pip yawned too. Close together, warm and safe, they fell asleep.", "picture":"The two cats sleep curled up under one blanket in the tent, the moon shines on the lake.","sound":null}]}
```
Repaired without asking: code fence and words around the object (first `{` to its matching `}`, strings respected), trailing
commas, `_` in the language tag, extra spaces, thoughts before "</think>", sound "", "none" or "null". A sound cue that
breaks a rule or a limit becomes null.
The rest, a cut-off answer included, is a Problem. A closing bracket that nothing opened is left out, a list with one text
counts as that text, and the language tag follows what is told. Each look and all six full picture prompts go through
ImageSafety, and with bedtime title, narration and pictures through StoryRules, while the chat model is still loaded. Looks,
style and pictures must be in English, title and narration in the language of the wish. Then one second request with the wish,
the first answer (up to 2900 characters: prompt and both answers share 4096 tokens) and every problem. The engine has no
randomness, so the same request twice would give the same answer.
A sleepy last page, a solved worry and no moral are only asked for in the prompt; code cannot check them.
## Order, owners and memory
| Step | Thread / process | Models in memory |
|---|---|---|
| check, take the engine | "story" worker, main process | chat model may be open |
| plan, at most one second request | "story" worker | chat model only |
| `unload()`; false ends the run | "story" worker | none; the turn is kept, so chat cannot load again |
| pictures 1 to 6 | `:imagegen`, a new process each | klein only (peak 2.8 GB), limit 8 minutes each |
| sounds, one per different cue | `:audiogen`, a new process each | sound model only (1.0 GB), limit 3 minutes each |
| voice, the title and six pages | `:voicegen`, a new process each | voice model only, limit 30 minutes for each part of a page, and 5 minutes without a step |
| save | "story" worker | none |
| `end()` | "story" worker, always, after the last process is dead | chat loads again with its next message |

`unload()` is called before media also when the plan came from disk. A missing picture is tried twice with different random
seeds, then the run ends with an error. A missing sound is tried once per run, then left out. `clean()` runs before each job.
UI and binding callbacks run on the main thread; only the worker writes the draft. Chat messages sent meanwhile wait.

Finishing: `save()` writes book.json once (the book's id depends on its bytes), then `StoryBook.load(source).save(filesDir,
source)`, then deletes the draft. After a kill in between, the same bytes give the same id: no double book. If StoryActivity
is visible the book opens in BookActivity at page 1, paused, sound off, and the voice on when any page is recorded (the phone's own voice, if it has one, reads the others); else the notification opens it.
## Stop
| Pressed during | What happens |
|---|---|
| waiting for the engine, unload | ends when that step returns, within a few seconds |
| plan | `turn.abort()`; during the model load it takes effect after the load, the screen shows "Stopping…" |
| picture or sound | unbind, the process dies, `clean()`; finished pages stay |
| voice | the same, then the book is saved with the pages recorded so far; its button on the shelf records the rest |
| save | the save finishes and the book is ready |
## Texts shown
- Progress: "Writing the story…", "Picture 2 of 6", "Sound 1 of 3", "Putting the book together…", "Stopping…". Below: "A book
  takes about half an hour. Keep your phone on the charger. You can leave the app and switch the screen off. If the phone closes the app,
  open Dreamworld again and it goes on."
- "Download FLUX.2 klein in Settings → Model → Pictures first." / "Choose Qwen4 as the chat model first."
- "Send one normal chat message first, so the app can check this phone."
- "The model is busy. Try again when it’s finished." / "Chat memory couldn’t be released. Restart the app, then continue."
- "The story couldn’t be written. Try other words for your wish." / "The story couldn’t be written. A bedtime story here
  leaves out “was lost”, and this one came back to it. Try another wish."
- "I can’t make a picture book of this wish. Please try another one."
- "Picture 3 couldn’t be drawn. Everything finished is kept. Continue later."
- "The last step didn’t close. Restart the app, then continue." / "The book couldn’t be saved. Check the free storage."
- Voice: "Recording the title", "Voice 3 of 6". Notes: "Some pages are read by the phone’s own voice." / "The voice couldn’t be
  recorded. The phone’s own voice reads this book." / "Only the title has no recording." / "Stopped. The pages that were recorded keep
  their voice." / "Stopped. The book is ready. “Record a voice for this book” records the rest." No voice on the
  phone, or a book in another language: no note, the phone's own voice reads as before.
- Stopped: "Stopped. 3 of 6 pictures are ready." Notes: "Made without sounds: the sound model isn’t on this phone." /
  "Some pages have no sound."
## Tests
Host, added to `scripts/test-tools.sh` (Java 17 and Android 9 calls only, no `String.isBlank`, no `readNBytes`):
- `StoryPlanTest`: the example; each repair; each Problem; cut-off answer; five pages; longest prompt within 1200; the same
  look word for word in all six; shared cues; prompt within 2048 tokens, so that 2048 stay free for the story; book.json loads in StoryBook.
- `StoryRulesTest`: who the wish is for; forbidden and allowed words in three languages; cues.
- `StoryDraftTest`: every state after a kill; damaged file; clean keeps finished files; double save gives one book.
- `StorySoundTest`: good noise, silence, constant full level, clipped, a file that is no WAV.
- `StoryVoiceTest`: the words as they are spoken, parts, each fault of a recording, the second seed, a book on the shelf.
- `VoiceModelsTest`: the file list, and which phones are offered it.
- `StoryChatTest`: the real queue of the engine with the chat's Stop, errors and our Stop.
- `StoryMakerTest` with a fake Phone: unload before the first picture; never two jobs at once; one second request; picture
  retry with another seed; two failures keep the rest; no sound model; Stop at every call, also with the app closed before the step ends; empty files; continue never redraws; end() once.
- `ImageJobTest`: the reference reaches the engine. Builds: debug with and without `-PTF_IMAGE_PREVIEW=1` (with it every picture is a test picture: never for a real run), one release compile.
- On the phone later: rotation, leaving the app and a kill in each step, main memory after unload, likeness of the cats
  over six pages, and whether the loops can be heard (AudioLoop and BookAudio both make them quieter).
