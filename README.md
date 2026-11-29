**HỌC PHẦN: PHÁT TRIỂN PHẦN MỀM CHO THIẾT BỊ DI ĐỘNG (ĐỀ TÀI: Sơ đồ chỗ ngồi Concert/Sân vận động)**
- **Họ và tên:** Nguyễn Tiến Sơn
- **Mã số sinh viên:** 24120133
- **Lớp:** 24CNTN

---

<p align="center"><img src="assets/banners/readme-1600x400.png" alt="yotsubaSTP" width="100%"></p>

<p align="center">
  <img src="assets/screenshots/01-events.png" alt="Events" width="15.5%">
  <img src="assets/screenshots/02-event-detail.png" alt="Select event" width="15.5%">
  <img src="assets/screenshots/03-waiting-room.png" alt="Waiting room" width="15.5%">
  <img src="assets/screenshots/04-seat-map.png" alt="Select seat" width="15.5%">
  <img src="assets/screenshots/05-checkout.png" alt="Pre-purchase" width="15.5%">
  <img src="assets/screenshots/06-ticket-pass.png" alt="Tickets" width="15.5%">
</p>
<p align="center"><sub>Typical user flow</sub></p>

<p align="center">
  <a href="https://youtu.be/Xbwjg9q8Eqo">
    <img src="https://img.shields.io/badge/Watch%20Demo%20Video-FF0000?style=for-the-badge&logo=youtube&logoColor=white" alt="Watch Demo Video on YouTube">
  </a>
</p>


## Architecture
<p align="center"><img src="assets/ARCHITECTURE.png" alt="Containers: the Android app signs in with Firebase and reaches the ticketing service through Cloudflare and a cloudflared tunnel; ticketing stores everything in PostgreSQL" width="100%"></p>


## Build and run
JDK 17+, Android SDK (compileSdk 37, minSdk 24).
```bash
cd android
./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest    # JVM unit tests
./gradlew installDebug         # connected device
```

🚧 Early development
