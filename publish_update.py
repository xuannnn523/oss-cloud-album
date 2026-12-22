#!/usr/bin/env python3
"""
Mac 端一键发布新版 APK 到阿里云 OSS 脚本（零第三方依赖，使用 Python 标准库直传）。
发布后，手机端「OSS云相册」(v1.1.0+) 打开时会自动弹出更新提示框：
- 点击「立即更新」-> 自动从私有 OSS 下载并覆盖安装
- 点击「暂不更新」-> 保持手机现有版本不变

用法:
1. 首次使用前，复制 `.oss-publish.json.example` 为 `.oss-publish.json` 并填入你的 OSS 配置。
2. 运行:
   python3 publish_update.py --apk ./OSS云相册-vivoX200s-v1.1.0.apk --code 2 --version 1.1.0 --notes "更新内容说明"
"""

import argparse
import base64
import datetime
import email.utils
import hashlib
import hmac
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

MANIFEST_KEY = "_app_update/version.json"


def oss_put_bytes(
    endpoint: str,
    bucket: str,
    ak: str,
    sk: str,
    object_key: str,
    data: bytes,
    content_type: str,
) -> None:
    parsed = urllib.parse.urlparse(
        endpoint if endpoint.startswith(("http://", "https://")) else f"https://{endpoint}"
    )
    scheme = parsed.scheme or "https"
    host_only = parsed.netloc
    bucket_host = f"{bucket}.{host_only}"
    date_gmt = email.utils.formatdate(usegmt=True)

    canonical_resource = f"/{bucket}/{object_key.lstrip('/')}"
    string_to_sign = f"PUT\n\n{content_type}\n{date_gmt}\n{canonical_resource}"
    signature = base64.b64encode(
        hmac.new(sk.encode("utf-8"), string_to_sign.encode("utf-8"), hashlib.sha1).digest()
    ).decode("utf-8")

    encoded_path = "/".join(urllib.parse.quote(seg, safe="") for seg in object_key.lstrip("/").split("/"))
    url = f"{scheme}://{bucket_host}/{encoded_path}"

    req = urllib.request.Request(url, data=data, method="PUT")
    req.add_header("Host", bucket_host)
    req.add_header("Date", date_gmt)
    req.add_header("Content-Type", content_type)
    req.add_header("Content-Length", str(len(data)))
    req.add_header("Authorization", f"OSS {ak}:{signature}")

    try:
        with urllib.request.urlopen(req, timeout=300) as resp:
            if resp.status not in (200, 201, 204):
                raise RuntimeError(f"OSS 返回异常状态码: HTTP {resp.status}")
    except urllib.error.HTTPError as err:
        body = err.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"上传 {object_key} 失败 (HTTP {err.code}): {body}") from err


def main() -> int:
    parser = argparse.ArgumentParser(description="发布新版 OSS云相册 APK 到阿里云 OSS")
    parser.add_argument(
        "--config",
        default=os.path.join(os.path.dirname(os.path.abspath(__file__)), ".oss-publish.json"),
        help="本地私有 OSS 发布配置文件路径 (默认: .oss-publish.json)",
    )
    parser.add_argument("--apk", required=True, help="待发布的已签名 APK 路径")
    parser.add_argument("--code", type=int, required=True, help="整数版本号 versionCode (例如 2, 3...)")
    parser.add_argument("--version", required=True, help="展示版本号 versionName (例如 1.1.0, 1.2.0)")
    parser.add_argument("--notes", default="功能优化与体验升级", help="手机弹窗展示的更新日志")
    args = parser.parse_args()

    if not os.path.isfile(args.config):
        print(f"❌ 找不到发布配置文件: {args.config}", file=sys.stderr)
        print("请先将 .oss-publish.json.example 复制为 .oss-publish.json 并填入你的 OSS 配置。", file=sys.stderr)
        return 1

    if not os.path.isfile(args.apk):
        print(f"❌ 找不到 APK 文件: {args.apk}", file=sys.stderr)
        return 1

    with open(args.config, "r", encoding="utf-8") as f:
        cfg = json.load(f)

    endpoint = cfg["endpoint"].strip()
    bucket = cfg["bucketName"].strip()
    ak = cfg["accessKeyId"].strip()
    sk = cfg["accessKeySecret"].strip()

    apk_bytes = open(args.apk, "rb").read()
    apk_key = f"_app_update/oss-cloud-album-v{args.code}.apk"

    print(f"⬆️ 正在上传安装包 ({len(apk_bytes) / (1024 * 1024):.2f} MB) -> oss://{bucket}/{apk_key} ...")
    oss_put_bytes(
        endpoint=endpoint,
        bucket=bucket,
        ak=ak,
        sk=sk,
        object_key=apk_key,
        data=apk_bytes,
        content_type="application/vnd.android.package-archive",
    )

    manifest = {
        "versionCode": args.code,
        "versionName": args.version,
        "apkObjectKey": apk_key,
        "apkSizeBytes": len(apk_bytes),
        "releaseNotes": args.notes,
        "publishedAt": datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
    }
    manifest_bytes = json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8")

    print(f"⬆️ 正在更新版本清单 -> oss://{bucket}/{MANIFEST_KEY} ...")
    oss_put_bytes(
        endpoint=endpoint,
        bucket=bucket,
        ak=ak,
        sk=sk,
        object_key=MANIFEST_KEY,
        data=manifest_bytes,
        content_type="application/json; charset=utf-8",
    )

    print(f"✅ 发布成功！手机端打开「OSS云相册」将自动弹窗提示升级至 v{args.version} (Build {args.code})。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
