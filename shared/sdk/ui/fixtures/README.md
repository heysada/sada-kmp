# Golden fixtures for the view renderers

What every renderer (`sdk/ui/web`, and the KMP and Flutter ones) draws and compares, made by the
design service's own code path ([ADR 031](../../../docs/decisions/031-dynamic-ui.md)):

- `bundle.json`: the seed's `design/bundle.v1`, as an app with no layers of its own gets it.
- `views/<slot>[.<case>].<lang>.json`: `{slot, lang, data, view}`: each seed slot's sample, and
  each data set in `services/design/tests/fixtures/`, filled (`sada_contracts.design.fill`) in
  English and in Arabic.

```bash
uv run --project services/design python sdk/ui/fixtures/generate.py          # write
uv run --project services/design python sdk/ui/fixtures/generate.py --check  # fail on drift
```

The script also writes `sdk/ui/web/src/seed/` (the words the renderer reads itself, and how
tokens derive from each other; no bundle: a renderer draws only with the app's own).

`chrome.json` (written by hand) is the one table of what a surface draws around its views: each
role's token, Material's roles (KMP `designColours`, Flutter `uiThemeData`) and the web's custom
properties (`chromeOf`). Each platform's tests check themselves against it. `sdk/ui/web/check.sh` fails when
any of it drifts from the seed.
