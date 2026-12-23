# Samsung Tools: rules for Claude

Small personal Android tools for one phone: a Samsung Galaxy M21 (Android 12, One UI Core 4.1).
The first tool is a screen recorder. The full plan is in `docs/PLAN.md`. Read it before starting work.

## Saving work (important)

- Work directly on `main`. The owner has approved pushing to `main`. Do not open pull requests unless asked.
- Commit often. Every small finished step gets its own commit.
- Push to `main` right after every commit. Never save everything up for one big commit at the end.
- Never commit something that breaks the build.

## Commit messages

- 3 lines at most in total. Credit lines count towards the 3, so leave them out if they do not fit.
- Use simple, everyday words. Anyone should understand it straight away.
- No jargon, no prefixes like `feat:` or `chore(ci):`, no long explanations.
- Good: `Add the 3-2-1 countdown before recording`
- Good: `Fix missing sound in saved videos`
- Bad: `refactor(encoder): decouple EGL ctx from muxer lifecycle`

## What the tools must always be

- Free. No paid services, libraries or accounts.
- Private. No internet permission, ads, tracking or sign-in.
- Quiet. No pop-ups asking for ratings, no nagging, no clutter.
- For this one phone only. Not for the Play Store and not for other people.
- Out of the way. While recording, the phone must work exactly as normal.

## Working habits

- Follow the milestones in `docs/PLAN.md` in order and tick off each step when it is done.
- If the plan turns out to be wrong, fix the plan in the same commit as the change.
- Say clearly what was tested on the real phone, what was only tested by computer, and what was not tested.
- Never commit signing keys, passwords or recordings. This repository can be seen by anyone.
- Each tool lives in its own folder, for example `screen-recorder/`.
