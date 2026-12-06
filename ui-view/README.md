# ui-view (Compose Multiplatform)

Draws a filled view (`design/node.v1`) with a design bundle (`design/bundle.v1`) as one
composable, `UiView`, on Android, iOS and the desktop JVM ([ADR 031](../../../docs/decisions/031-dynamic-ui.md)).
It is the Kotlin twin of [`sdk/ui/web`](../web/README.md): the same catalog, the same tokens, the
same golden fixtures. It names no product, and it uses no Material component: a product's SDK puts
it inside its own screens. Apache-2.0 ([LICENSE](LICENSE)).

```kotlin
UiView(
    view = part.view,
    bundle = bundle,                  // the app's design (DesignKeeper); draw once it has come
    mode = Mode.Dark,
    locale = "ar",
    disabled = !canAnswer,
    busy = sending,
) { press -> send(press) }            // UiAction(nodeId, action, values)
```

A host builds it from source as a composite build:

```kotlin
includeBuild("../../ui/kmp") {
    name = "ui-kmp"
    dependencySubstitution {
        substitute(module("ui.view:ui-view")).using(project(":view"))
        substitute(module("ui.view:ui-material")).using(project(":material"))
    }
}
```

- **Tokens**: `Tokens.of(bundle, mode)`. A number is logical pixels (dp, sp for type).
- **Style**: a component's defaults, then its variant's, then the node's own; four values are
  logical sides and corners, so Arabic is right to left by construction. Each side's border has
  its own width, as CSS's. **States** (hover, pressed, focus, disabled, selected, invalid, busy)
  apply in that order. Text inherits colour, size, weight and line height down the tree, as CSS.
- **Forms**: fields collect by `field.name`; required, kinds and every rule are checked on the
  device with the rule's own message; a stepper moves here (`next`/`back`/`skip`, then the answers
  to check). `answer`, `submit` and `tool` call `onAction`; `link`, `copy` and `dismiss` happen
  here. After one answer goes nothing else does until `busy` or `disabled` changes, or the host
  calls `UiViewState.release()`.
- A `date` field opens the host's `datePicker` when it gives one (Rafiq's is Material's); without
  one, and for a time, it is typed.
- A viewer who can't answer (`disabled`) sees the content but not the controls that answer.
- An unknown component draws as a muted placeholder, with its children.
- **The app's design**: `DesignKeeper` holds it with its ETag (`open`/`close` while a surface
  shows it, `seen(version)` for a view of a newer design) and, with a `BundleShelf`, saves the
  body as the service sent it, so offline a device draws with the last design it read.
  `:material`'s `designColours(bundle, dark)` gives what a host draws around views the design's
  colours, by [the one table](../README.md).
- The renderer ships no bundle: only its words, generated at build time from
  `sdk/ui/web/src/seed/words.json`, which `sdk/ui/fixtures/generate.py` writes from the design
  service.

## Gate

`./check.sh`: Spotless (ktlint) and detekt; on the JVM the rules, the tokens, every fixture drawn
light and dark against its golden image (`view/src/jvmTest/goldens`), and presses, Other…, a
stepped form, a held answer and its release; the common tests on the iOS simulator; the Android
library and the iOS targets.

After a change to how the seed looks, write the goldens again and look at them:

```bash
./gradlew :view:jvmTest -Pui.record     # then view/src/jvmTest/goldens/*.png
```
