# Dreamworld: the player and the format of a book

An experiment, in debug builds only (the APK in Releases is one). Open **Chats > Dreamworld**. The sample book has six pages
and opens paused, with **Voice off** and **Sound off**. Opening, saving and replaying a finished book needs no model.

## Make a new book

Choose **New story**, write one wish and tap **Make my book**. It needs Qwen4 as the chat model and FLUX.2 klein. The
first time the app also checks the phone's GPU with one question; if it asks for a normal chat message first, send one.
**New story** shows which downloads are missing. A book takes about half an hour and is made in the background, with
progress and Stop in the notification. Without the sound model the book has pictures only. How it works is in [DREAMWORLD-MAKER.md](DREAMWORLD-MAKER.md).

### The recorded voice

With the story voice (**Settings > Model > Story voice**, or the row in **New story**; 1.4 GB, Apache License 2.0) an English
book is read aloud by a voice that is recorded after the sounds: the title and each page. It shows only in a build with
all four `libcaramel_*.so`, from Android 10 on, on a phone with 8 GB of memory or more. A book that is already on the shelf gets the
button **Record a voice for this book**. Without the voice, and in other languages, the phone's own voice reads.

## Import a finished book

Choose **My books > Import folder**. Put a UTF-8 `book.json` and every file it names directly in the same folder. The app
copies the book into its private storage, so the folder can go away afterwards.

```json
{
  "title": "The Rain's Long Way Home",
  "language": "en",
  "pages": [
    {"narration": "Two cats counted raindrops.", "image": "tent.png", "sound": "rain.wav"},
    {"narration": "The lake fell quiet.", "image": "lake.png"}
  ]
}
```

- `"voice": "page1.wav"` on a page and `"titleVoice": "title.wav"` beside the title are recordings of the narration, both optional.
- Use a BCP 47 language tag and 1 to 24 pages. Each page needs narration (up to 3,000 characters) and an image. Sound is
  optional. Use the same sound name again to keep the loop going across pages.
- Use letters A to Z, digits, hyphens and underscores for file names, with one of the endings PNG, WebP, JPG, WAV, OGG and MP3.
  Clips can have up to 8 MiB, pictures up to 32 MiB, all files together 128 MiB, and `book.json` 256 KiB.
- See [the complete sample](app/src/debug/assets/dreamworld/book.json).

## Checks

`sh scripts/test-tools.sh` tests the reading of a book, its limits, saving, deleting, replay and page timing on the computer.
