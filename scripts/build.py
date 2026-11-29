"""Package Navichy assets and compiled APK into a Mochy CodeModule zip."""

import argparse
import json
import os
import zipfile


def validate_json(path: str) -> None:
    with open(path, encoding="utf-8") as f:
        json.load(f)


def build_code_zip(apk_path: str, out_path: str) -> None:
    validate_json("manifest.json")
    validate_json("pack.json")

    if not os.path.isfile(apk_path):
        raise FileNotFoundError(
            f"Compiled APK not found at {apk_path}. Build :app:assembleRelease first."
        )

    os.makedirs(os.path.dirname(out_path) or ".", exist_ok=True)
    with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as z:
        z.write("manifest.json", "manifest.json")
        z.write(apk_path, "module.apk")
        if os.path.isfile("assets/icon.png"):
            z.write("assets/icon.png", "icon.png")
        if os.path.isfile("assets/banner.png"):
            z.write("assets/banner.png", "banner.png")

    print(f"Packaged {out_path} ({os.path.getsize(out_path)} bytes)")


def main() -> None:
    parser = argparse.ArgumentParser(description="Package Navichy Mochy module zip.")
    parser.add_argument(
        "--apk",
        default=os.path.join(
            "app", "build", "outputs", "apk", "release", "app-release-unsigned.apk"
        ),
        help="Path to the compiled module APK",
    )
    parser.add_argument(
        "--out",
        default=os.path.join("dist", "navichy-unsigned.mochyymodule.zip"),
        help="Output .mochyymodule.zip path",
    )
    args = parser.parse_args()
    build_code_zip(args.apk, args.out)


if __name__ == "__main__":
    main()
