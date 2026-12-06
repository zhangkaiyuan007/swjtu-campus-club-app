# Local Asset Attribution and Licensing Ledger (Spec S15)

In compliance with project specification rule S15, this application makes zero runtime requests to external university pages, font CDNs, or JavaScript CDNs. Every visual, typographic, and geometric asset is stored locally under `server/resources/static/` and served by Ktor.

## 1. SWJTU Xipu Campus Cartography and Reference Photographs

| Local Path | Subject | Source Domain and Attribution |
| :--- | :--- | :--- |
| `static/assets/map/xipu_gameboard_tex.jpg` | Cleaned 2023 Xipu Campus Master Plan ground texture | Adapted for educational coursework from Southwest Jiaotong University Office of Capital Construction and Planning (`jjgh.swjtu.edu.cn`, 2023 Xipu Campus Master Plan) |
| `static/assets/photos/real_library.jpg` | SWJTU Xipu Campus Library crescent facade | Southwest Jiaotong University / Wikimedia Commons educational campus archive |
| `static/assets/photos/real_x3_leeds.jpg` | Building 3 (SWJTU-Leeds Joint School) | SWJTU-Leeds Joint School official campus introduction (`leeds.swjtu.edu.cn`) |
| `static/assets/photos/real_gym.jpg` | Xipu Flying Saucer Gymnasium | Southwest Jiaotong University campus facilities archive (`swjtu.edu.cn`) |
| `static/assets/photos/real_innovation.jpg` | Student Innovation and Maker Center | Southwest Jiaotong University campus archive (`swjtu.edu.cn`) |
| `static/assets/photos/real_locomotive.jpg` | Locomotive Park steam locomotive plaza | Southwest Jiaotong University Locomotive Museum archive (`swjtu.edu.cn`) |
| `static/assets/photos/real_south_gate.jpg` | Xipu South Gate historic stone arch | Southwest Jiaotong University campus heritage archive (`swjtu.edu.cn`) |

## 2. Activity Cover Artwork

Square editorial illustrations under `static/assets/covers/` (`cover_guitar.jpg`, `cover_acm.jpg`, `cover_bball.jpg`, `cover_zine.jpg`, `cover_vinyl.jpg`) were generated offline specifically for this coursework repository and carry no third-party copyright restrictions.

## 3. Bundled Fonts and Vendor Libraries

| Local Path | Package | License |
| :--- | :--- | :--- |
| `static/assets/fonts/InterVar.ttf` | Inter Variable (`rsms/inter`) | SIL Open Font License 1.1 |
| `static/assets/fonts/NotoSansSC-*.otf` | Noto Sans CJK SC (`notofonts`) | SIL Open Font License 1.1 |
| `static/assets/fonts/NotoSerif*.ttf` | Noto Serif (`notofonts`) | SIL Open Font License 1.1 |
| `static/assets/vendor/three.min.js` | Three.js WebGL Engine (`mrdoob/three.js`) | MIT License |
