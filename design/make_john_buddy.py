# Makes John's energy pictures for the Daily briefing (his morning apartment, then John in it in each energy mood)
import base64
import json
import os
import sys
from pathlib import Path
SPENDING_CAP = 8.00  # dollars, across every run
GUESS_PER_PICTURE = 0.15  # Google doesn't report a price; check AI Studio's usage page for the real one
MODEL = "gemini-nano-banana-2.1"
ASPECT = "4:3"
SIZE = "2K"
VERSIONS = 3  # versions of each picture
OUT_FOLDER = Path(__file__).parent / "john-buddy" / "candidates"
LEDGER = OUT_FOLDER / "ledger.json"
APP_PICTURES = Path(__file__).parent.parent / "android" / "app" / "src" / "main" / "res" / "drawable-nodpi"
APP_WIDTH = 1200  # pixels across in the app, enough for the card on a sharp phone screen
JOHN_FOLDER = Path("C:/Vibes/Datebook/Google Home/data")  # Nestor's John pictures (the hare in the grey suit), on white
JOHN_SOURCES = [JOHN_FOLDER / "office-scenes" / "hare-seated-suit.png", JOHN_FOLDER / "wall-scenes" / "hare-watch.png"]
STYLE = (
    "A polished, stylised 3D animated-film look, like a frame from a modern animated feature: soft global "
    "illumination, rich but gentle colour, clean glossy materials, crisp detail. Frutiger Aero mood: bright, airy, "
    "optimistic, lots of glass, white, sky blue, aqua and fresh green plants."
)
ROOM = (
    "The inside of a stylish small city apartment early in the morning, seen straight on at eye level in a wide "
    "landscape view. The back wall is one big floor-to-ceiling window looking over a glass city skyline at sunrise: a "
    "peach and sky-blue sky, warm golden light pouring in from the low sun on the left and laying long soft shadows "
    "across a pale wooden floor. On the left, a neatly made bed with white sheets, a light blue blanket and a small "
    "nightstand with a round alarm clock. On the right, a white kitchen counter with a sleek coffee machine, a white mug "
    "and a bar stool, and a leafy green plant in a glass pot. A small grey sofa under the window. The middle of the "
    "floor, in front of the window, is open and clear, so a character could stand there without hiding anything. "
    "Nobody is in the room. No people, no animals, no text, no logos, no watermark, no user interface. " + STYLE
)
MOODS = {  # what John is doing for each energy score: the dry, deadpan detective, just up for the day
    "great": "standing tall in the open middle of the room in front of the sunny window, wearing dark sunglasses, "
             "giving the viewer a confident thumbs-up with a small, dry, satisfied half-smile; tie neat",
    "good": "standing upright and relaxed in the open middle of the room, holding a white coffee mug in one paw, "
            "looking at the viewer with a calm, dry, deadpan look; tie neat",
    "ok": "standing in the open middle of the room in the middle of a huge yawn, eyes squeezed shut and one paw over "
          "his mouth, a white coffee mug in the other paw; his ears droop a little and his tie is slightly loose",
    "low": "slumped on the grey sofa under the window, sunk low into the cushions, shoulders down, chin resting on one "
           "paw, eyes half-closed, tie loosened and collar open, a full untouched white coffee mug beside him",
    "none": "fast asleep in the bed under the light blue blanket, in grey striped pyjamas, his long ears flopped "
            "across the pillow, eyes closed, peaceful; the alarm clock on the nightstand; the room is the same but "
            "the light is a little softer"
}
MOOD_PROMPT = (
    "The first picture is John's apartment. The other pictures show John: a hare in a light grey suit, white shirt and "
    "dark tie. Put John into the apartment, keeping the room exactly as it is (same window, light, furniture and "
    "camera). Keep exactly the same character as in his pictures: the same face, fur colour, long ears, proportions, "
    "suit and the same polished stylised 3D look. His eyes are a soft aqua. He is {mood}. Light him with the room's "
    "warm sunrise light from the window. He is the clear focus of the picture, about half the picture's height. No "
    "text, no other characters, no logos, no watermark."
)
TIMES = {  # the window through the day, like Nestor's wall; the mood pictures themselves are "morning"
    "night": "late at night: a dark navy sky with a few stars, the city's windows and street lights glowing, the "
             "apartment lit only by a warm table lamp and the city's glow",
    "bluehour": "blue hour just before sunrise: a deep blue sky fading to violet at the horizon, the city's lights "
                "still on, cool soft blue light in the room",
    "midday": "bright midday: the sun high up out of sight, a deep blue sky with a few white clouds, crisp white "
              "daylight filling the room with short shadows",
    "golden": "golden hour in the late afternoon: warm golden light from a low sun on the right, long warm shadows "
              "across the floor to the left",
    "sunset": "sunset: a pink, orange and violet sky, the sun low on the right near the horizon, warm rosy light and "
              "soft purple shadows in the room"
}
TIME_PROMPT = (
    "Edit this picture. Keep everything exactly the same: the room, the furniture, the camera, and John, his pose, "
    "his clothes and his face. Only change the time of day seen through the window and the light in the room to "
    "{time}. No text, no logos, no watermark."
)

# Read what has been spent so far
def load_ledger():
    # No ledger yet means nothing spent
    if not LEDGER.exists():
        return {"spent": 0.0, "pictures": []}
    return json.loads(LEDGER.read_text(encoding="utf-8"))

# Save what has been spent
def save_ledger(ledger):
    LEDGER.write_text(json.dumps(ledger, indent=2), encoding="utf-8")

# Ask Google for one picture (from a prompt, or an edit of source pictures) and return its bytes
def make_picture(prompt, sources):
    from google import genai
    from google.genai import types
    client = genai.Client()
    config = types.GenerateContentConfig(response_modalities=["IMAGE"],
                                         image_config=types.ImageConfig(aspect_ratio=ASPECT, image_size=SIZE))
    contents = [types.Part.from_bytes(data=source.read_bytes(), mime_type="image/png") for source in sources] + [prompt]
    response = client.models.generate_content(model=MODEL, contents=contents, config=config)
    candidate = response.candidates[0] if response.candidates else None

    # An empty reply (refused or failed): say why, so the picture can be retried or reworded
    if not candidate or not candidate.content or not candidate.content.parts:
        reason = candidate.finish_reason if candidate else getattr(response, "prompt_feedback", None)
        raise RuntimeError(f"Google sent back no picture (reason: {reason})")

    # Find the picture among the parts of the reply
    for part in candidate.content.parts:
        # The picture is the part that carries data
        if part.inline_data and part.inline_data.data:
            data = part.inline_data.data
            return data if isinstance(data, bytes) else base64.b64decode(data)
    raise RuntimeError("Google replied without a picture: " + (response.text or "no text"))

# Make one picture unless it exists already, a source is missing or it would pass the cap
def make_one(ledger, name, prompt, sources=()):
    path = OUT_FOLDER / f"{name}.png"
    missing = [str(source) for source in sources if not source.exists()]

    # Never pay twice for the same picture
    if path.exists():
        print(f"  {path.name} is already there")
        return

    # A picture it is edited from has to exist
    if missing:
        print(f"  Skipped {name}: {', '.join(missing)} isn't there")
        return

    # Only list what a run would make
    if ledger.get("plan_only"):
        ledger["planned"] += 1
        print(f"  Would make {path.name} (about ${GUESS_PER_PICTURE:.2f})")
        return

    # Stop before going over the cap
    if ledger["spent"] + GUESS_PER_PICTURE > SPENDING_CAP:
        print(f"  Skipped {name}: it would pass the ${SPENDING_CAP:.2f} cap.")
        return
    picture = None

    # Try twice, since an empty reply often works the second time
    for attempt in (1, 2):
        # A failed try is reported, not fatal
        try:
            picture = make_picture(prompt, sources)
            break
        except Exception as error:
            print(f"  Try {attempt} for {name} failed: {error}")

    # Both tries failed: move on to the next picture
    if picture is None:
        return
    path.write_bytes(picture)
    ledger["spent"] += GUESS_PER_PICTURE
    ledger["pictures"].append(name)
    save_ledger(ledger)
    print(f"  Made {path.name} (spent about ${ledger['spent']:.2f} so far)")

# The empty apartment, VERSIONS times, for Aden to pick one
def run_rooms(ledger):
    # Every version
    for version in range(1, VERSIONS + 1):
        make_one(ledger, f"room-{version}", ROOM)

# John in the picked apartment in each mood, VERSIONS times
def run_moods(ledger, room):
    sources = [OUT_FOLDER / f"room-{room}.png"] + JOHN_SOURCES

    # Every mood
    for mood, doing in MOODS.items():
        # Every version
        for version in range(1, VERSIONS + 1):
            make_one(ledger, f"john-{mood}-{version}", MOOD_PROMPT.format(mood=doing), sources)

# Each picked mood picture (e.g. "great=2") relit for every other time of day; the pick itself is the morning one
def run_times(ledger, picks):
    # Every picked mood picture
    for pick in picks:
        mood, version = pick.split("=")
        source = OUT_FOLDER / f"john-{mood}-{version}.png"
        morning = OUT_FOLDER / f"john-{mood}-morning.png"

        # The morning picture is the pick, copied for free
        if source.exists() and not morning.exists() and not ledger.get("plan_only"):
            morning.write_bytes(source.read_bytes())

        # Every other time of day
        for time, light in TIMES.items():
            make_one(ledger, f"john-{mood}-{time}", TIME_PROMPT.format(time=light), [source])

# Shrink every mood at every time into the app as WebP (john_good_midday.webp and so on); needs no key
def export_to_app():
    from PIL import Image
    times = ["morning", *TIMES]
    missing = []

    # Every mood at every time of day
    for mood in MOODS:
        # Each time's picture, if it has been made
        for time in times:
            source = OUT_FOLDER / f"john-{mood}-{time}.png"

            # Note missing pictures and go on
            if not source.exists():
                missing.append(source.name)
                continue
            picture = Image.open(source).convert("RGB")
            picture = picture.resize((APP_WIDTH, round(picture.height * APP_WIDTH / picture.width)), Image.LANCZOS)
            picture.save(APP_PICTURES / f"john_{mood}_{time}.webp", "WEBP", quality=80, method=6)
    print(f"Exported {len(MOODS) * len(times) - len(missing)} pictures to {APP_PICTURES}")

    # Say what's still to be made
    if missing:
        print(f"Missing: {', '.join(missing)}")

# Run what was asked for: "rooms", "moods <room>", "times <mood>=<version> ...", "export" to put them in the app, or
# "plan [room]" to only list it
def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else "plan"
    plan_only = mode == "plan"

    # Exporting only shrinks pictures already made
    if mode == "export":
        export_to_app()
        return

    # The key has to be in the environment to make pictures
    if not plan_only and not os.environ.get("GEMINI_API_KEY"):
        print("Set GEMINI_API_KEY first, e.g. in Git Bash: export GEMINI_API_KEY=...")
        sys.exit(1)
    OUT_FOLDER.mkdir(parents=True, exist_ok=True)
    ledger = load_ledger()
    ledger["plan_only"] = plan_only
    ledger["planned"] = 0

    # Each mode makes one set of pictures; the plan lists the rooms, the moods for a room, and the times still to come
    if mode == "rooms":
        run_rooms(ledger)
    elif mode == "moods" and len(sys.argv) > 2:
        run_moods(ledger, sys.argv[2])
    elif mode == "times" and len(sys.argv) > 2:
        run_times(ledger, sys.argv[2:])
    elif plan_only:
        run_rooms(ledger)

        # The moods are listed once a room is named
        if len(sys.argv) > 2:
            run_moods(ledger, sys.argv[2])
        print(f"  Then {len(MOODS) * len(TIMES)} relit pictures, one per mood and time, once the moods are picked")
        ledger["planned"] += len(MOODS) * len(TIMES)
    else:
        print("Modes: rooms, moods <room>, times <mood>=<version> ..., export, plan [room] (list only, no key needed)")
        sys.exit(1)

    # Say what a real run would cost, or what this run has cost
    if plan_only:
        print(f"Still to make: {ledger['planned']} pictures, about ${ledger['planned'] * GUESS_PER_PICTURE:.2f} "
              f"(cap ${SPENDING_CAP:.2f}).")
    else:
        print(f"Done. Spent about ${ledger['spent']:.2f} of ${SPENDING_CAP:.2f}. Pictures are in {OUT_FOLDER}")
main()
