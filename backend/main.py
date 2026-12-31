"""
Crosspost Warrior — Production Extraction & Processing Backend (FastAPI)
Single canonical yt-dlp + FFmpeg backend with:
- Persistent SQLite job tracking inside CW_WORK_DIR (survives restarts when backed by a volume)
- Strict Bearer-token auth via EXTRACTOR_API_KEY (refuses public unprotected extraction unless
  CW_ALLOW_UNAUTHENTICATED=true is explicitly opted in for local testing)
- Configurable concurrency semaphore (CW_MAX_CONCURRENT_JOBS) & per-IP rate limiting
- Strict SSRF / private-network / IPv6-mapped / DRM URL validation before invoking yt-dlp
- Subprocess argument arrays only (no shell execution)
- Isolated per-job UUID storage directories with canonical path confinement checks
- Real progress tracking, HTTP Range 206 streaming (resume support), cancel & TTL cleanup
- Structured JSON logging that never emits secrets or Authorization headers
"""

import collections
import hmac
import ipaddress
import json
import logging
import os
import re
import shutil
import socket
import sqlite3
import subprocess
import threading
import time
import uuid
from pathlib import Path
from typing import Dict, List, Optional
from urllib.parse import urlparse

from fastapi import Depends, FastAPI, Header, HTTPException, Request
from fastapi.responses import FileResponse, JSONResponse, StreamingResponse
from pydantic import BaseModel, Field

APP_VERSION = "2.1.0"
WORK_ROOT = Path(os.environ.get("CW_WORK_DIR", "/tmp/crosspost_warrior_jobs")).resolve()
WORK_ROOT.mkdir(parents=True, exist_ok=True)
DB_PATH = WORK_ROOT / "jobs.db"

EXTRACTOR_API_KEY = os.environ.get("EXTRACTOR_API_KEY", "").strip()
ALLOW_UNAUTHENTICATED = os.environ.get("CW_ALLOW_UNAUTHENTICATED", "false").strip().lower() == "true"
YOUTUBE_API_KEY = os.environ.get("YOUTUBE_API_KEY", "").strip()
MAX_FILESIZE = os.environ.get("CW_MAX_FILESIZE", "500M").strip()
JOB_TTL_SECONDS = int(os.environ.get("CW_JOB_TTL_SECONDS", "3600"))
MAX_CONCURRENT_JOBS = max(1, min(8, int(os.environ.get("CW_MAX_CONCURRENT_JOBS", "2"))))
RATE_LIMIT_PER_MIN = max(5, min(300, int(os.environ.get("CW_RATE_LIMIT_PER_MIN", "30"))))
EXTRACT_TIMEOUT_SEC = max(15, min(120, int(os.environ.get("CW_EXTRACT_TIMEOUT_SEC", "45"))))
DOWNLOAD_TIMEOUT_SEC = max(60, min(900, int(os.environ.get("CW_DOWNLOAD_TIMEOUT_SEC", "420"))))

BLOCKED_HOSTS = {
    "localhost",
    "localhost.localdomain",
    "metadata.google.internal",
    "metadata.goog",
    "169.254.169.254",
    "0.0.0.0",
    "::1",
}

DRM_DOMAINS = (
    "netflix.com",
    "hulu.com",
    "disneyplus.com",
    "max.com",
    "primevideo.com",
)

SAFE_JOB_ID = re.compile(r"^[a-f0-9-]{36}$")

# ---------------------------------------------------------------------------
# Structured JSON logging (never logs secrets or Authorization headers)
# ---------------------------------------------------------------------------

logger = logging.getLogger("crosspost_warrior.extractor")
logger.setLevel(logging.INFO)
if not logger.handlers:
    _handler = logging.StreamHandler()
    _handler.setFormatter(logging.Formatter("%(message)s"))
    logger.addHandler(_handler)


def log_event(event: str, level: str = "INFO", **fields):
    payload = {
        "ts": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "level": level,
        "event": event,
    }
    for k, v in fields.items():
        if k.lower() in {"authorization", "api_key", "apikey", "token", "secret", "extractor_api_key"}:
            continue
        payload[k] = v
    logger.info(json.dumps(payload, default=str))


# ---------------------------------------------------------------------------
# App & Middleware (Rate limiting + Security headers)
# ---------------------------------------------------------------------------

app = FastAPI(title="Crosspost Warrior Extraction API", version=APP_VERSION)

_rate_buckets: Dict[str, collections.deque] = {}
_rate_lock = threading.Lock()
_concurrency_sem = threading.Semaphore(MAX_CONCURRENT_JOBS)


@app.middleware("http")
async def security_and_rate_limit_middleware(request: Request, call_next):
    path = request.url.path
    if path.startswith("/api/"):
        client_ip = request.headers.get("x-forwarded-for", "").split(",")[0].strip() or (
            request.client.host if request.client else "unknown"
        )
        now = time.time()
        with _rate_lock:
            bucket = _rate_buckets.setdefault(client_ip, collections.deque())
            while bucket and (now - bucket[0]) > 60.0:
                bucket.popleft()
            if len(bucket) >= RATE_LIMIT_PER_MIN:
                log_event("rate_limit_exceeded", level="WARN", path=path)
                return JSONResponse(
                    status_code=429,
                    content={"detail": f"Rate limit exceeded ({RATE_LIMIT_PER_MIN}/min). Retry shortly."},
                )
            bucket.append(now)

    response = await call_next(request)
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["Cache-Control"] = "no-store"
    return response


# ---------------------------------------------------------------------------
# Persistent SQLite Job Store
# ---------------------------------------------------------------------------

_db_lock = threading.Lock()
_processes: Dict[str, subprocess.Popen] = {}


def _init_db():
    with _db_lock:
        conn = sqlite3.connect(DB_PATH)
        try:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS jobs (
                    job_id TEXT PRIMARY KEY,
                    status TEXT NOT NULL,
                    url TEXT NOT NULL,
                    bytes_downloaded INTEGER NOT NULL DEFAULT 0,
                    total_bytes INTEGER NOT NULL DEFAULT -1,
                    speed_bytes_per_sec INTEGER NOT NULL DEFAULT 0,
                    filename TEXT NOT NULL DEFAULT '',
                    file_path TEXT NOT NULL DEFAULT '',
                    message TEXT NOT NULL DEFAULT '',
                    error TEXT,
                    updated_at REAL NOT NULL
                )
                """
            )
            # Mark any orphaned in-flight jobs from a previous container restart as FAILED for clean recovery
            conn.execute(
                """
                UPDATE jobs
                SET status='FAILED',
                    error='Backend restarted while job was running. Retry to resume.',
                    message='Interrupted by server restart',
                    updated_at=?
                WHERE status IN ('QUEUED', 'DOWNLOADING', 'PROCESSING')
                """,
                (time.time(),),
            )
            conn.commit()
        finally:
            conn.close()


def _db_upsert_job(row: dict):
    with _db_lock:
        conn = sqlite3.connect(DB_PATH)
        try:
            conn.execute(
                """
                INSERT INTO jobs (
                    job_id, status, url, bytes_downloaded, total_bytes,
                    speed_bytes_per_sec, filename, file_path, message, error, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(job_id) DO UPDATE SET
                    status=excluded.status,
                    bytes_downloaded=excluded.bytes_downloaded,
                    total_bytes=excluded.total_bytes,
                    speed_bytes_per_sec=excluded.speed_bytes_per_sec,
                    filename=excluded.filename,
                    file_path=excluded.file_path,
                    message=excluded.message,
                    error=excluded.error,
                    updated_at=excluded.updated_at
                """,
                (
                    row["jobId"],
                    row["status"],
                    row.get("url", ""),
                    int(row.get("bytesDownloaded", 0)),
                    int(row.get("totalBytes", -1)),
                    int(row.get("speedBytesPerSec", 0)),
                    row.get("filename", ""),
                    row.get("filePath", ""),
                    row.get("message", ""),
                    row.get("error"),
                    float(row.get("updatedAt", time.time())),
                ),
            )
            conn.commit()
        finally:
            conn.close()


def _db_get_job(jid: str) -> Optional[dict]:
    with _db_lock:
        conn = sqlite3.connect(DB_PATH)
        conn.row_factory = sqlite3.Row
        try:
            cur = conn.execute("SELECT * FROM jobs WHERE job_id=?", (jid,))
            r = cur.fetchone()
            if not r:
                return None
            return {
                "jobId": r["job_id"],
                "status": r["status"],
                "url": r["url"],
                "bytesDownloaded": r["bytes_downloaded"],
                "totalBytes": r["total_bytes"],
                "speedBytesPerSec": r["speed_bytes_per_sec"],
                "filename": r["filename"],
                "filePath": r["file_path"],
                "message": r["message"],
                "error": r["error"],
                "updatedAt": r["updated_at"],
            }
        finally:
            conn.close()


def _db_update_fields(jid: str, **fields):
    fields["updated_at"] = time.time()
    col_map = {
        "status": "status",
        "bytesDownloaded": "bytes_downloaded",
        "totalBytes": "total_bytes",
        "speedBytesPerSec": "speed_bytes_per_sec",
        "filename": "filename",
        "filePath": "file_path",
        "message": "message",
        "error": "error",
        "updated_at": "updated_at",
    }
    sets = []
    vals = []
    for k, v in fields.items():
        if k in col_map:
            sets.append(f"{col_map[k]}=?")
            vals.append(v)
    if not sets:
        return
    vals.append(jid)
    with _db_lock:
        conn = sqlite3.connect(DB_PATH)
        try:
            conn.execute(f"UPDATE jobs SET {', '.join(sets)} WHERE job_id=?", vals)
            conn.commit()
        finally:
            conn.close()


def _db_count_active() -> int:
    with _db_lock:
        conn = sqlite3.connect(DB_PATH)
        try:
            cur = conn.execute("SELECT COUNT(*) FROM jobs WHERE status IN ('QUEUED', 'DOWNLOADING', 'PROCESSING')")
            return int(cur.fetchone()[0])
        finally:
            conn.close()


def cleanup_old_jobs():
    cutoff = time.time() - JOB_TTL_SECONDS
    stale: List[str] = []
    with _db_lock:
        conn = sqlite3.connect(DB_PATH)
        try:
            cur = conn.execute(
                "SELECT job_id FROM jobs WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED') AND updated_at < ?",
                (cutoff,),
            )
            stale = [r[0] for r in cur.fetchall()]
            if stale:
                conn.executemany("DELETE FROM jobs WHERE job_id=?", [(j,) for j in stale])
                conn.commit()
        finally:
            conn.close()
    for jid in stale:
        _processes.pop(jid, None)
        d = WORK_ROOT / jid
        if d.exists():
            shutil.rmtree(d, ignore_errors=True)


_init_db()


# ---------------------------------------------------------------------------
# Security helpers
# ---------------------------------------------------------------------------

def verify_auth(authorization: Optional[str] = Header(default=None)):
    """Enforce Bearer token auth whenever EXTRACTOR_API_KEY is configured.
    If no key is configured, reject requests unless CW_ALLOW_UNAUTHENTICATED=true is explicitly set."""
    if not EXTRACTOR_API_KEY:
        if ALLOW_UNAUTHENTICATED:
            return
        raise HTTPException(
            status_code=503,
            detail="EXTRACTOR_API_KEY is not configured on the server. Set EXTRACTOR_API_KEY in Cloud Run environment variables.",
        )
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Missing Bearer API token.")
    provided = authorization.removeprefix("Bearer ").strip()
    if not hmac.compare_digest(provided, EXTRACTOR_API_KEY):
        log_event("auth_rejected", level="WARN")
        raise HTTPException(status_code=403, detail="Invalid Bearer API token.")


def _is_blocked_ip(ip_obj: ipaddress._BaseAddress) -> bool:
    if (
        ip_obj.is_private
        or ip_obj.is_loopback
        or ip_obj.is_link_local
        or ip_obj.is_multicast
        or ip_obj.is_reserved
        or ip_obj.is_unspecified
    ):
        return True
    if isinstance(ip_obj, ipaddress.IPv6Address) and ip_obj.ipv4_mapped:
        return _is_blocked_ip(ip_obj.ipv4_mapped)
    return False


def validate_public_url(raw_url: str) -> str:
    url = raw_url.strip()
    if not url or len(url) > 2048:
        raise HTTPException(status_code=400, detail="URL must be 1–2048 characters.")
    parsed = urlparse(url)
    if parsed.scheme.lower() not in ("https", "http"):
        raise HTTPException(status_code=400, detail="Only HTTP/HTTPS URLs are supported.")
    if parsed.username or parsed.password:
        raise HTTPException(status_code=400, detail="Embedded URL credentials are not allowed.")
    host = (parsed.hostname or "").lower().rstrip(".")
    if not host:
        raise HTTPException(status_code=400, detail="URL is missing a hostname.")
    if host in BLOCKED_HOSTS or host.endswith(".local") or host.endswith(".internal"):
        raise HTTPException(status_code=400, detail="Internal or private hosts are blocked.")
    if any(host == d or host.endswith("." + d) for d in DRM_DOMAINS):
        raise HTTPException(status_code=403, detail="DRM-protected streaming services are not supported.")

    try:
        infos = socket.getaddrinfo(host, parsed.port or (443 if parsed.scheme == "https" else 80))
    except socket.gaierror:
        raise HTTPException(status_code=400, detail="Unable to resolve hostname.")

    if not infos:
        raise HTTPException(status_code=400, detail="Hostname did not resolve to any IP.")
    for info in infos:
        ip_str = info[4][0]
        try:
            ip_obj = ipaddress.ip_address(ip_str)
        except ValueError:
            raise HTTPException(status_code=400, detail="Invalid resolved IP address.")
        if _is_blocked_ip(ip_obj):
            raise HTTPException(status_code=403, detail="Resolved IP belongs to a restricted network.")
    return url


def job_dir(job_id: str) -> Path:
    if not SAFE_JOB_ID.match(job_id):
        raise HTTPException(status_code=400, detail="Invalid job identifier.")
    candidate = (WORK_ROOT / job_id).resolve()
    if not str(candidate).startswith(str(WORK_ROOT) + os.sep):
        raise HTTPException(status_code=400, detail="Path confinement violation.")
    return candidate


def _ytdlp_version() -> Optional[str]:
    try:
        out = subprocess.check_output(["yt-dlp", "--version"], text=True, timeout=5)
        return out.strip()
    except Exception:
        return None


def _ffmpeg_version() -> Optional[str]:
    if not shutil.which("ffmpeg"):
        return None
    try:
        out = subprocess.check_output(["ffmpeg", "-version"], text=True, timeout=5)
        first = out.splitlines()[0].strip() if out else "installed"
        return first[:80]
    except Exception:
        return "installed"


def _parse_int(raw: str) -> int:
    try:
        return int(float(raw))
    except (TypeError, ValueError):
        return 0


# ---------------------------------------------------------------------------
# Request schemas
# ---------------------------------------------------------------------------

class ExtractRequest(BaseModel):
    url: str = Field(..., min_length=8, max_length=2048)


class DownloadRequest(BaseModel):
    url: str = Field(..., min_length=8, max_length=2048)
    formatId: Optional[str] = Field(default=None, max_length=64)
    maxHeight: int = Field(default=720, ge=144, le=2160)


class DiscoverRequest(BaseModel):
    query: str = Field(..., min_length=2, max_length=160)
    country: str = Field(default="US", min_length=2, max_length=4)
    language: str = Field(default="en", min_length=2, max_length=8)
    limit: int = Field(default=15, ge=1, le=30)


# ---------------------------------------------------------------------------
# Health & Auth Check Endpoints
# ---------------------------------------------------------------------------

@app.get("/health")
@app.get("/api/health")
def health():
    ytdlp_ver = _ytdlp_version()
    ffmpeg_ver = _ffmpeg_version()
    auth_policy = (
        "BEARER_REQUIRED"
        if EXTRACTOR_API_KEY
        else ("LOCAL_OPEN_OPT_IN" if ALLOW_UNAUTHENTICATED else "UNCONFIGURED_LOCKED")
    )
    return {
        "ok": ytdlp_ver is not None,
        "version": APP_VERSION,
        "ytDlpVersion": ytdlp_ver,
        "ffmpegAvailable": ffmpeg_ver is not None,
        "ffmpegVersion": ffmpeg_ver,
        "authRequired": bool(EXTRACTOR_API_KEY),
        "authPolicy": auth_policy,
        "youtubeApiConfigured": bool(YOUTUBE_API_KEY),
        "maxFilesize": MAX_FILESIZE,
        "maxConcurrentJobs": MAX_CONCURRENT_JOBS,
        "activeJobs": _db_count_active(),
        "persistentJobDb": DB_PATH.exists(),
    }


@app.get("/api/auth-check", dependencies=[Depends(verify_auth)])
def auth_check():
    """Allows the Android Connect Extractor screen to verify Bearer authentication cleanly."""
    return {"ok": True, "authVerified": True, "version": APP_VERSION}


# ---------------------------------------------------------------------------
# Extraction & Download Endpoints
# ---------------------------------------------------------------------------

@app.post("/api/extract", dependencies=[Depends(verify_auth)])
def extract_metadata(req: ExtractRequest):
    if not _ytdlp_version():
        raise HTTPException(status_code=503, detail="yt-dlp is not installed on this server.")
    safe_url = validate_public_url(req.url)
    log_event("extract_requested", host=urlparse(safe_url).hostname)

    cmd = [
        "yt-dlp",
        "--dump-json",
        "--no-playlist",
        "--no-warnings",
        "--socket-timeout", "15",
        "--", safe_url,
    ]
    try:
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=EXTRACT_TIMEOUT_SEC)
    except subprocess.TimeoutExpired:
        raise HTTPException(status_code=504, detail="Metadata extraction timed out.")
    if proc.returncode != 0:
        err = (proc.stderr or "Extraction failed.").strip().splitlines()[-1][:300]
        log_event("extract_failed", level="WARN", reason=err[:120])
        raise HTTPException(status_code=422, detail=err)

    data = json.loads(proc.stdout)
    formats_out = []
    seen = set()
    for f in data.get("formats") or []:
        if f.get("drm"):
            continue
        vcodec = f.get("vcodec") or "none"
        if vcodec == "none":
            continue
        height = f.get("height") or 0
        ext = (f.get("ext") or "mp4").lower()
        fid = str(f.get("format_id") or "")
        if not fid or not re.match(r"^[A-Za-z0-9_+.-]{1,40}$", fid):
            continue
        key = (height, ext)
        if key in seen or height <= 0:
            continue
        seen.add(key)
        formats_out.append({
            "formatId": fid,
            "label": f"{height}p ({ext.upper()})",
            "height": int(height),
            "ext": ext,
            "filesizeBytes": int(f.get("filesize") or f.get("filesize_approx") or -1),
            "hasAudio": (f.get("acodec") or "none") != "none",
        })
    formats_out.sort(key=lambda x: x["height"], reverse=True)

    return {
        "title": str(data.get("title") or "Untitled Video")[:200],
        "uploader": str(data.get("uploader") or data.get("channel") or "")[:120],
        "extractor": str(data.get("extractor_key") or data.get("extractor") or "generic"),
        "webpageUrl": str(data.get("webpage_url") or safe_url),
        "thumbnailUrl": data.get("thumbnail"),
        "durationMs": int((data.get("duration") or 0) * 1000),
        "viewCount": int(data.get("view_count") or 0),
        "likeCount": int(data.get("like_count") or 0),
        "formats": formats_out[:12],
    }


def _run_download_job(jid: str, safe_url: str, format_id: Optional[str], max_height: int):
    acquired = _concurrency_sem.acquire(timeout=300)
    if not acquired:
        _db_update_fields(jid, status="FAILED", error="Server busy; queue wait timed out.", message="Timed out waiting for worker")
        return

    try:
        current = _db_get_job(jid)
        if not current or current["status"] == "CANCELLED":
            return

        target_dir = job_dir(jid)
        target_dir.mkdir(parents=True, exist_ok=True)
        output_tpl = str(target_dir / "%(id)s.%(ext)s")

        if format_id and re.match(r"^[A-Za-z0-9_+.-]{1,40}$", format_id):
            fmt_expr = f"{format_id}+bestaudio[ext=m4a]/bestaudio/{format_id}"
        else:
            fmt_expr = (
                f"bestvideo[height<={max_height}][ext=mp4]+bestaudio[ext=m4a]/"
                f"best[height<={max_height}][ext=mp4]/best[height<={max_height}]"
            )

        cmd = [
            "yt-dlp",
            "--no-playlist",
            "--newline",
            "--max-filesize", MAX_FILESIZE,
            "--socket-timeout", "20",
            "--retries", "3",
            "--format", fmt_expr,
            "--merge-output-format", "mp4",
            "-o", output_tpl,
            "--progress-template",
            "CW_PROGRESS|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s",
            "--", safe_url,
        ]

        _db_update_fields(jid, status="DOWNLOADING", message="Starting yt-dlp extraction...")
        started_at = time.time()

        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        _processes[jid] = proc

        assert proc.stdout is not None
        for line in proc.stdout:
            if (time.time() - started_at) > DOWNLOAD_TIMEOUT_SEC:
                proc.terminate()
                _db_update_fields(jid, status="FAILED", error="Download exceeded server time limit.", message="Timed out")
                return
            line = line.strip()
            if line.startswith("CW_PROGRESS|"):
                parts = line.split("|")
                dl = _parse_int(parts[1]) if len(parts) > 1 else 0
                total = _parse_int(parts[2]) if len(parts) > 2 else -1
                est = _parse_int(parts[3]) if len(parts) > 3 else -1
                spd = _parse_int(parts[4]) if len(parts) > 4 else 0
                cur = _db_get_job(jid)
                if cur and cur["status"] == "CANCELLED":
                    proc.terminate()
                    return
                _db_update_fields(
                    jid,
                    bytesDownloaded=dl,
                    totalBytes=total if total > 0 else est,
                    speedBytesPerSec=spd,
                    message="Downloading stream via yt-dlp...",
                )
            elif "[Merger]" in line or "[ffmpeg]" in line or "Merging formats" in line:
                _db_update_fields(jid, status="PROCESSING", speedBytesPerSec=0, message="Merging audio & video with FFmpeg...")

        stderr_text = proc.stderr.read() if proc.stderr else ""
        rc = proc.wait()

        cur = _db_get_job(jid)
        if cur and cur["status"] == "CANCELLED":
            return

        if rc != 0:
            err = (stderr_text or "yt-dlp exited with an error.").strip().splitlines()[-1][:300]
            log_event("download_failed", level="WARN", jobId=jid, reason=err[:120])
            _db_update_fields(jid, status="FAILED", error=err, message="Extraction failed.")
            return

        mp4_files = sorted(target_dir.glob("*.mp4"), key=lambda p: p.stat().st_size, reverse=True)
        if not mp4_files:
            mp4_files = sorted(
                [p for p in target_dir.iterdir() if p.is_file() and p.suffix.lower() in {".mp4", ".webm", ".mkv", ".mov"}],
                key=lambda p: p.stat().st_size,
                reverse=True,
            )

        if not mp4_files or mp4_files[0].stat().st_size == 0:
            _db_update_fields(jid, status="FAILED", error="No verified video file was produced.", message="Missing output file.")
            return

        final_file = mp4_files[0]
        fsize = final_file.stat().st_size
        _db_update_fields(
            jid,
            status="COMPLETED",
            filename=final_file.name,
            filePath=str(final_file),
            bytesDownloaded=fsize,
            totalBytes=fsize,
            speedBytesPerSec=0,
            message="Ready for verified download.",
        )
        log_event("download_completed", jobId=jid, sizeBytes=fsize)
    except Exception as exc:
        log_event("download_exception", level="ERROR", jobId=jid, reason=str(exc)[:120])
        _db_update_fields(jid, status="FAILED", error=str(exc)[:300], message="Server exception.")
    finally:
        _processes.pop(jid, None)
        _concurrency_sem.release()


@app.post("/api/download", dependencies=[Depends(verify_auth)])
def start_download(req: DownloadRequest):
    cleanup_old_jobs()
    if not _ytdlp_version():
        raise HTTPException(status_code=503, detail="yt-dlp is not installed on this server.")
    safe_url = validate_public_url(req.url)
    jid = str(uuid.uuid4())
    _db_upsert_job({
        "jobId": jid,
        "status": "QUEUED",
        "url": safe_url,
        "bytesDownloaded": 0,
        "totalBytes": -1,
        "speedBytesPerSec": 0,
        "filename": "",
        "filePath": "",
        "message": "Queued on extraction backend...",
        "error": None,
        "updatedAt": time.time(),
    })
    log_event("download_queued", jobId=jid, host=urlparse(safe_url).hostname, maxHeight=req.maxHeight)
    worker = threading.Thread(target=_run_download_job, args=(jid, safe_url, req.formatId, req.maxHeight), daemon=True)
    worker.start()
    return {"jobId": jid, "status": "QUEUED"}


@app.get("/api/jobs/{jid}", dependencies=[Depends(verify_auth)])
def get_job_status(jid: str):
    if not SAFE_JOB_ID.match(jid):
        raise HTTPException(status_code=400, detail="Invalid job identifier.")
    info = _db_get_job(jid)
    if not info:
        raise HTTPException(status_code=404, detail="Job not found.")
    return {k: v for k, v in info.items() if k != "filePath" and k != "url"}


@app.get("/api/jobs/{jid}/file", dependencies=[Depends(verify_auth)])
def stream_job_file(jid: str, request: Request):
    d = job_dir(jid)
    info = _db_get_job(jid)
    if not info or info["status"] != "COMPLETED":
        raise HTTPException(status_code=409, detail="File is not ready yet.")
    file_path = Path(info["filePath"]).resolve()
    if not str(file_path).startswith(str(d) + os.sep) or not file_path.exists():
        raise HTTPException(status_code=404, detail="Processed file not found.")

    file_size = file_path.stat().st_size
    range_header = request.headers.get("range")
    if range_header and range_header.startswith("bytes="):
        m = re.match(r"bytes=(\d+)-(\d*)", range_header)
        if m:
            start = int(m.group(1))
            end = int(m.group(2)) if m.group(2) else file_size - 1
            if start >= file_size or end < start:
                raise HTTPException(status_code=416, detail="Range not satisfiable.")
            end = min(end, file_size - 1)
            length = end - start + 1

            def _iter_range():
                with open(file_path, "rb") as f:
                    f.seek(start)
                    remaining = length
                    while remaining > 0:
                        chunk = f.read(min(65536, remaining))
                        if not chunk:
                            break
                        remaining -= len(chunk)
                        yield chunk

            return StreamingResponse(
                _iter_range(),
                status_code=206,
                media_type="video/mp4",
                headers={
                    "Content-Range": f"bytes {start}-{end}/{file_size}",
                    "Accept-Ranges": "bytes",
                    "Content-Length": str(length),
                    "Content-Disposition": f'attachment; filename="{file_path.name}"',
                },
            )

    return FileResponse(
        path=file_path,
        media_type="video/mp4",
        filename=file_path.name,
        headers={"Accept-Ranges": "bytes"},
    )


@app.delete("/api/jobs/{jid}", dependencies=[Depends(verify_auth)])
def cancel_and_delete_job(jid: str):
    d = job_dir(jid)
    _db_update_fields(jid, status="CANCELLED", message="Cancelled by user")
    proc = _processes.pop(jid, None)
    if proc:
        try:
            proc.terminate()
        except Exception:
            pass
    if d.exists():
        shutil.rmtree(d, ignore_errors=True)
    log_event("job_cancelled", jobId=jid)
    return {"ok": True, "jobId": jid}


@app.post("/api/discover", dependencies=[Depends(verify_auth)])
def discover_videos(req: DiscoverRequest):
    """Real discovery using yt-dlp ytsearch metadata only (no scraping of protected pages)."""
    if not _ytdlp_version():
        raise HTTPException(status_code=503, detail="yt-dlp is not installed on this server.")
    query = req.query.strip()
    search_spec = f"ytsearch{req.limit}:{query}"
    cmd = [
        "yt-dlp",
        "--dump-json",
        "--flat-playlist",
        "--no-warnings",
        "--socket-timeout", "15",
        "--", search_spec,
    ]
    try:
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=35)
    except subprocess.TimeoutExpired:
        raise HTTPException(status_code=504, detail="Discovery search timed out.")
    if proc.returncode != 0:
        err = (proc.stderr or "Discovery query failed.").strip().splitlines()[-1][:300]
        raise HTTPException(status_code=502, detail=err)

    items = []
    for line in proc.stdout.splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            entry = json.loads(line)
        except json.JSONDecodeError:
            continue
        vid_id = str(entry.get("id") or "")
        url = str(entry.get("url") or "")
        if not url.startswith("http") and vid_id:
            url = f"https://www.youtube.com/watch?v={vid_id}"
        if not url:
            continue
        views = int(entry.get("view_count") or 0)
        likes = int(entry.get("like_count") or 0)
        eng = round((likes / views) * 100.0, 2) if views > 0 and likes > 0 else None
        items.append({
            "id": vid_id or str(uuid.uuid4()),
            "title": str(entry.get("title") or "Untitled")[:200],
            "channelTitle": str(entry.get("channel") or entry.get("uploader") or "")[:120],
            "sourceUrl": url,
            "thumbnailUrl": entry.get("thumbnail") or (entry.get("thumbnails", [{}])[-1].get("url") if entry.get("thumbnails") else None),
            "durationMs": int((entry.get("duration") or 0) * 1000),
            "viewCount": views,
            "likeCount": likes,
            "commentCount": int(entry.get("comment_count") or 0),
            "engagementRate": eng,
            "source": "BACKEND_YTDLP",
            "country": req.country.upper(),
            "language": req.language.lower(),
        })
    return {"source": "BACKEND_YTDLP", "items": items}
