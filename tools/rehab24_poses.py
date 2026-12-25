"""Runs the app's own pose model over the REHAB24-6 videos, for Rehab246Test (docs/exercise-engine.md).

uv run --python 3.12 --with mediapipe python tools/rehab24_poses.py <dataset folder>

Reads every .mp4 below the folder and writes <folder>/mp/<video>.npy: frames x 33 x (x, y, visibility).
"""
import multiprocessing
import pathlib
import sys

MODEL = pathlib.Path(__file__).parent.parent / "app/src/main/assets/pose_landmarker_lite.task"
FRAME_STEP = 2  # the videos are 30 frames a second, the app analyses about 15
LONG_SIDE = 640  # as the app's camera


def extract(job):
    video, out = job
    import cv2
    import mediapipe as mp
    import numpy as np
    from mediapipe.tasks.python import BaseOptions, vision

    # The same settings as PoseDetector.kt.
    options = vision.PoseLandmarkerOptions(
        base_options=BaseOptions(model_asset_path=str(MODEL)),
        running_mode=vision.RunningMode.VIDEO,
        num_poses=1,
        min_pose_detection_confidence=0.5,
        min_pose_presence_confidence=0.5,
        min_tracking_confidence=0.5,
    )
    capture, poses, index = cv2.VideoCapture(str(video)), [], 0
    with vision.PoseLandmarker.create_from_options(options) as landmarker:
        while True:
            ok, frame = capture.read()
            if not ok:
                break
            if index % FRAME_STEP == 0:
                height, width = frame.shape[:2]
                scale = LONG_SIDE / max(height, width)
                small = cv2.resize(frame, (round(width * scale), round(height * scale)), interpolation=cv2.INTER_AREA)
                image = mp.Image(image_format=mp.ImageFormat.SRGB, data=cv2.cvtColor(small, cv2.COLOR_BGR2RGB))
                found = landmarker.detect_for_video(image, index * 1000 // 30).pose_landmarks
                poses.append([[p.x * width, p.y * height, p.visibility] for p in found[0]] if found else [[0, 0, 0]] * 33)
            index += 1
    if not poses:
        raise RuntimeError(f"No frames in {video}")
    np.save(out, np.array(poses, dtype="<f8"))
    return video.name, len(poses)


if __name__ == "__main__":
    folder = pathlib.Path(sys.argv[1])
    (folder / "mp").mkdir(exist_ok=True)
    jobs = [(v, folder / "mp" / f"{v.stem}.npy") for v in sorted(folder.rglob("*.mp4"))]
    with multiprocessing.Pool(4) as pool:
        for name, count in pool.imap_unordered(extract, [j for j in jobs if not j[1].exists()]):
            print(name, count, "poses", flush=True)
