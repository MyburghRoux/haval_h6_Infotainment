# H6 Dash: UX rules

The rules every page follows (2026-12-20). They come from in-car UX guidance: Google's Android
Automotive design guidelines, the NHTSA visual-manual distraction guidelines (glances of 2 s or
less), ISO 15008 (legibility of in-vehicle displays) and WCAG 2.1 contrast.

The screen: 12.3 in, 1920 × 720, about 167 px per inch, so **1 px ≈ 0.15 mm** and design units are
pixels. The driver sits about 70 cm away, on the right (right-hand drive).

## Size

| What | Minimum | Why |
|---|---|---|
| Touch target (what reacts to a tap) | **76 px tall** (≈ 12 mm), and 76 px wide | Android Automotive's minimum; a moving car makes taps land up to 5 mm off |
| Visible button | 64 px tall | Looks like what it is; the target around it is still 76 |
| Space between targets | 12 px | A miss lands in a gap, not on the neighbour |
| Rows of switches or chips (parked settings) | 64 px apart, the whole row band tappable | Lists stay on one screen; the band is the target |
| Body text, labels, button text | **22 px** | ≈ 3.3 mm cap height at 70 cm: ISO 15008's 20 arc-minutes |
| Secondary text (units, hints) | 18 px | Read when parked, not at a glance |
| Card titles | 17 px caps, tracked | Labels, not content |
| Key value on a card | 56 px or more | Readable in one glance |

Nothing smaller than 16 px is drawn anywhere. In code, `Draw.legible()` holds the type scale: a page asking
for 12–15 px gets 17, 16–17 gets 19, 18–20 gets 22; `textFit` never shrinks below 16 and cuts the end
off with "…" instead. The view-based pages (Car, Data, Test) use the same scale through `Ui`.

## Glance

- **One idea a card.** A card answers one question ("how much fuel?"); its key value is the biggest
  thing on it.
- **At most 6 cards a page (3 columns × 2 rows), at most 6 controls a card.** A page that needs more
  is split, or the rest moves to a page used when parked.
- **Driver's side first.** What's used while moving sits on the right, nearest the driver; settings
  and rarely used items on the left.
- **No reading needed to act.** Buttons say what they do in two or three words. Explanations are one
  line, under the controls, in secondary text.

## Contrast

- Text: at least **4.5 : 1** against its card (WCAG AA), in day and night.
- "No value" dashes and disabled controls: at least 3 : 1.
- Colour never carries meaning alone: a warning also has a word ("low", "open", "hot").
- Colours: red is the accent and "on"; amber is a warning; orange-red is danger; green is fine.

## Touch

- A tap gives feedback within 100 ms: the button lights at once, and the car's answer follows.
- Anything that changes the car while driving takes **one tap**, except actions that move several
  things at once (Close all, Open all), which ask for a second tap within 5 s.
- Resets and deletions only when parked, and they ask first.
- Swipes are only for adjusting a value (temperature); nothing important is only reachable by a swipe.

## Header and rail

- **Header (76 px):** clock and outside temperature, status chips, quick temperature and fan,
  now playing; on the right the page tabs of the current section. Header buttons are 56 px circles
  with a 76 px target.
- **Rail (78 px, bottom):** six sections, icon and label, 22 px. The open section is lit; a section
  with something waiting (a fill-up) flashes.
