# Video fixtures

Tiny clips for the tests of `video-support`, also used by the dev server and the web UI's e2e tests.
Generated once with FFmpeg 9.0 (static build with libx264, libx265 and libvpx) and ExifTool:

```bash
f() { ffmpeg -hide_banner -loglevel error -y "$@"; }
# H.264 Baseline 3.1 1280x720, 2 s, AAC, creation time 2025-07-14T16:20:00Z. Baseline, so that every decoder plays it,
# also the software decoder of Android 5 (the API 21 emulator)
f -f lavfi -i "color=c=0x336699:size=1280x720:rate=30:duration=2,drawbox=x='40+t*500':y=300:w=120:h=120:color=white:t=fill" \
  -f lavfi -i "sine=frequency=440:duration=2" -c:v libx264 -profile:v baseline -level 3.1 -preset veryslow -crf 30 \
  -pix_fmt yuv420p -c:a aac -b:a 12k -ac 1 -metadata creation_time=2025-07-14T16:20:00Z -movflags +faststart clip-720p.mp4
# The same with a rotation of 90° and the location 43.3188 N, 11.3308 E (©xyz)
f -display_rotation -90 -i clip-720p.mp4 -c copy -metadata creation_time=2025-07-14T16:20:00Z \
  -movflags +faststart clip-rotated.mp4
exiftool -overwrite_original -UserData:GPSCoordinates="43.3188, 11.3308" clip-rotated.mp4
# H.264 320x240, 1.2 s (shorter than 2 s)
f -f lavfi -i "testsrc2=size=320x240:rate=30:duration=1.2" -c:v libx264 -preset veryslow -crf 40 \
  -pix_fmt yuv420p -movflags +faststart clip-short.mp4
# HEVC 640x360, 1 s, QuickTime
f -f lavfi -i "testsrc2=size=640x360:rate=30:duration=1" -c:v libx265 -preset slow -crf 40 -pix_fmt yuv420p \
  -tag:v hvc1 -x265-params log-level=error clip-hevc.mov
# VP8 320x240, 1 s, WebM
f -f lavfi -i "testsrc2=size=320x240:rate=30:duration=1" -c:v libvpx -b:v 100k -crf 40 clip-vp8.webm
# AAC only, 1 s
f -f lavfi -i "sine=frequency=440:duration=1" -c:a aac -b:a 12k -ac 1 -movflags +faststart audio-only.mp4
# The first 700 bytes of the 720p clip: an MP4 header without its movie box
head -c 700 clip-720p.mp4 > truncated.mp4
```
