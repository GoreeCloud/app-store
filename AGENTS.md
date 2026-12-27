# App Store engineering instructions

- Work through pull requests. `main` is protected.
- Never run a test or script that installs, removes or changes anything on a real phone. Those tests are for disposable emulators in hosted CI.
- A screen, widget or animation is built only after its drawing is approved. Then compare the picture that CI keeps with the drawing.
- Show nothing from a catalog that `trust` refused. Never catch a refusal and go on.
- `store/catalog.py` and `Catalog.kt` accept exactly the same files. Change both together, and add one broken example for each new rule in `make_test_catalogs.py`.
- Keep these apart in code and words: signed with the right key, made by a known maker, and safe. Show unknown as unknown.
- Never invent cryptography. No real signing key, password, private address or list of someone's apps belongs in this repository.
- Android's own confirmation always decides. Never go around it, Play Protect or developer verification.
- A button that can't work yet says so. Never pretend to download or install.
- The name under the icon is "App Store".
- Never weaken or skip a test to make a check pass. Record a failure and its cause in `CHANGELOG.md` before fixing it.
- Update `docs/` in the same pull request. Claim only what was tested, on the exact commit.
