# The exercise figure

Makes the moving pictures of a person doing each exercise (`app/src/main/res/drawable-nodpi/figure_*.webp`).
Each file is one exercise: 25 pictures in a 5 × 5 grid, from the resting position to the target.

The angles are not chosen here. `poses.json` is written from the app's own `DemoPoses`, and
`exercises.js` puts a 3D person into them, with the chair, wall, step or mat the exercise needs.
`DemoPicturesTest` fails when the app's angles change and the pictures have not been made again.

## Making them again

1. Write the app's angles: `DEMO_POSES=write ./gradlew testDebugUnitTest --tests '*DemoPicturesTest*'`
2. Put two downloads in `downloads/`, which is not committed:
   - `downloads/avatar/`: `Sports_Male_04.fbx` and its `m026_body_color`, `m026_body_normal`,
     `m026_head_color` and `m026_head_normal` `.tga` files, from
     [Microsoft Rocketbox](https://github.com/microsoft/Microsoft-Rocketbox) (MIT).
   - `downloads/three/`: the npm package `three` 0.188.0, unpacked (it holds a `package/` folder).
3. Run `node server.mjs`. It listens on this computer only.
4. Look at the poses first: open `http://localhost:8791/sheet.html?ids=mini_squat,heel_slide&steps=0,12,24`,
   then see `out/sheet0.png`. `window.checks` lists the app's angle beside the one measured on the person.
5. Open `http://localhost:8791/export.html` and wait about a minute until `window.done` is `true`.
   `window.report` gives, for each exercise, the width, the height, the largest difference from the app's
   angle in degrees, and any edge where the picture was cut off.
6. Run `./build.sh` (needs `cwebp`).
