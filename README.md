# YSM Studio (APK native, offline)

Editor animasi/pose/emote untuk model Yes Steve Model (YSM), native Android (Java + OpenGL ES 2.0, tanpa WebView).

Build: push folder ini ke GitHub → tab Actions → "Build APK" → unduh artifact `YSMStudio-apk`.

Fitur: buka ZIP YSM (cube + poly_mesh), putar/zoom/geser kamera, tap pilih tulang, gizmo Putar/Geser/Skala,
mode Tarik (IK), timeline keyframe, loop/ping-pong/sinus, foto/video referensi di belakang model,
impor OBJ + auto-rig humanoid, edit rangka, ekspor JSON animasi/model, simpan ZIP YSM.

## Pembaruan converter emot Roblox (.rbxm)
- Retarget 1:1 untuk SEMUA tulang (badan, kepala, lengan, lengan bawah, tangan, paha, betis, kaki) termasuk puntiran (twist), bukan hanya arah tulang.
- Kurva Roblox dibaca lengkap (mode konstan/linear/kubik + tangen), default 60 FPS.
- Sub-sampling adaptif otomatis di bagian gerakan sulit (sudut Euler berputar cepat), galat vs gerakan asli < 0,5°.
- Kontinuitas sudut Euler antar frame (mencegah tangan "berputar liar" saat interpolasi).

## Alat extra animasi (tab Impor)
- **Periksa extra.json (pratinjau)**: pilih satu/banyak file JSON → laporan (durasi, tulang cocok/tidak, lompatan sudut) → pratinjau di model tanpa mengubah paket.
- **Gabung extra0, extra1… → extra.animation.json**: pilih banyak file → digabung otomatis (urut extra0, extra1, …; ID bentrok dinomori ulang) → simpan file atau langsung masukkan ke paket model.
