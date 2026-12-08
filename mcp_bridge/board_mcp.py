"""StoryBoard v3.0 MCP tools for StoryStudio.

Lightweight, zero-daemon file-backed Studio Brain stored in:
  <ROOT>/workspaces/
    active_context.json              # Auto-updated active project/episode (zero-prompt awareness)
    studio_preferences.json          # Global Director Taste Profile (shared by all AIs)
    <project_id>/                    # Isolated Novel / Channel workspace
      project.json                   # Project metadata, voice, style, asset roots
      memory.json                    # Unified Project Memory (100% shared across AIs)
      meeting_room.json              # Shared AI Meeting Room (decisions, handoffs, critiques)
      episodes/
        <episode_id>/
          board.json                 # Visual Storyboard & Infinite Canvas + AI Audit Ledger
"""

from __future__ import annotations

import json
import os
import re
import time
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Annotated, Any

from pydantic import Field


VALID_NODE_TYPES = {
    "scene",
    "character",
    "location",
    "sprite_sheet",
    "note",
    "milestone",
    "task",
}
VALID_STATUSES = {"planned", "in_progress", "done", "locked", "needs_redo"}
IMAGE_EXTS = {".png", ".jpg", ".jpeg", ".webp"}


def _now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def _slug(name: str) -> str:
    s = re.sub(r"[^a-zA-Z0-9_-]+", "_", (name or "").strip()).strip("_").lower()
    return s or f"item_{int(time.time())}"


def _resolve_ai_name(ai_name: str = "") -> str:
    """Resolve the AI agent name, falling back to STORYSTUDIO_AI_NAME env var."""
    cleaned = (ai_name or "").strip()
    if cleaned and cleaned.lower() not in ("ai", "unknown", "agent", "assistant"):
        return cleaned
    env_name = os.environ.get("STORYSTUDIO_AI_NAME", "").strip()
    return env_name or cleaned or "ai"


def _atomic_write_json(path: Path, data: Any) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(f".tmp.{os.getpid()}.{int(time.time() * 1000)}")
    tmp.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    os.replace(tmp, path)


def _read_json(path: Path, default: Any) -> Any:
    if not path.exists():
        return default
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return default


def _ws_root(root: Path) -> Path:
    d = root / "workspaces"
    d.mkdir(parents=True, exist_ok=True)
    return d


def _prefs_path(root: Path) -> Path:
    return _ws_root(root) / "studio_preferences.json"


def _active_ctx_path(root: Path) -> Path:
    return _ws_root(root) / "active_context.json"


def _project_dir(root: Path, project_id: str) -> Path:
    return _ws_root(root) / _slug(project_id)


def _episode_dir(root: Path, project_id: str, episode_id: str) -> Path:
    return _project_dir(root, project_id) / "episodes" / _slug(episode_id)


def _board_path(root: Path, project_id: str, episode_id: str) -> Path:
    return _episode_dir(root, project_id, episode_id) / "board.json"


def _chars_path(root: Path, project_id: str) -> Path:
    return _project_dir(root, project_id) / "characters_master.json"


def _sync_episode_cast_card(root: Path, project_id: str, episode_id: str, ai_author: str = "director") -> dict[str, Any] | None:
    """Keep a dedicated 'Episode Cast Roster' section card on the episode canvas listing all characters in this episode."""
    bpath = _board_path(root, project_id, episode_id)
    board = _read_json(bpath, None)
    if board is None:
        return None
    bible = _read_json(_chars_path(root, project_id), {"project_id": _slug(project_id), "characters": []})
    eid = _slug(episode_id)
    ep_chars = [c for c in bible.get("characters", []) if eid in [ _slug(e) for e in (c.get("episodes_appeared") or []) ]]
    lines = []
    for c in ep_chars:
        voice = f" | Voice: {c.get('locked_voice')}" if c.get("locked_voice") else ""
        scars = ""
        if c.get("permanent_scars"):
            scars += f" | Scars: {', '.join(c['permanent_scars'])}"
        if c.get("active_injuries"):
            inj_txt = ", ".join(i.get("desc", str(i)) if isinstance(i, dict) else str(i) for i in c["active_injuries"])
            scars += f" | Active Injuries: {inj_txt}"
        lines.append(f"• {c.get('name')} ({c.get('role', 'Cast')}): {c.get('personality', '')}{voice}{scars}")
    body = "\n".join(lines) if lines else "No characters assigned to this episode yet. Call studio_upsert_character to add cast."
    nodes = board.setdefault("nodes", [])
    now = _now_iso()
    card = next((n for n in nodes if n.get("id") == "episode_cast_roster"), None)
    if card:
        card["title"] = f"Episode Cast Roster ({len(ep_chars)})"
        card["notes"] = body
        card["last_edited_by"] = _resolve_ai_name(ai_author)
        card["updated_at"] = now
    else:
        card = {
            "id": "episode_cast_roster",
            "type": "character",
            "title": f"Episode Cast Roster ({len(ep_chars)})",
            "notes": body,
            "image_path": "",
            "status": "locked",
            "x": 40.0,
            "y": 40.0,
            "w": 360.0,
            "h": max(180.0, 90.0 + len(ep_chars) * 44.0),
            "created_by": _resolve_ai_name(ai_author),
            "last_edited_by": _resolve_ai_name(ai_author),
            "step_label": "Cast Roster",
            "contributors": [{"ai": _resolve_ai_name(ai_author), "step": "Cast Roster", "action": "synced", "at": now}],
            "updated_at": now,
            "redo_reason": "",
            "failed_ai": "",
            "tags": ["cast_roster", "section"],
        }
        nodes.insert(0, card)
    _save_board(bpath, board)
    return card


def set_active_context(root: Path, project_id: str, episode_id: str) -> dict[str, Any]:
    pmeta = _read_json(_project_dir(root, project_id) / "project.json", {})
    board = _read_json(_board_path(root, project_id, episode_id), {})
    ctx = {
        "project_id": _slug(project_id),
        "episode_id": _slug(episode_id),
        "project_title": pmeta.get("title", project_id),
        "episode_title": board.get("title", episode_id),
        "updated_at": _now_iso(),
    }
    _atomic_write_json(_active_ctx_path(root), ctx)
    return ctx


def get_active_context(root: Path) -> dict[str, Any]:
    """Return the active project/episode, or auto-detect the most recently updated episode."""
    ctx = _read_json(_active_ctx_path(root), None)
    if ctx and ctx.get("project_id") and ctx.get("episode_id"):
        if _board_path(root, ctx["project_id"], ctx["episode_id"]).exists():
            return ctx
    ws = _ws_root(root)
    best_mtime = -1.0
    best_pair: tuple[str, str] | None = None
    for pdir in sorted(d for d in ws.iterdir() if d.is_dir() and not d.name.startswith(".")):
        ep_root = pdir / "episodes"
        if not ep_root.exists():
            continue
        for edir in sorted(d for d in ep_root.iterdir() if d.is_dir()):
            bf = edir / "board.json"
            if bf.exists():
                mt = bf.stat().st_mtime
                if mt > best_mtime:
                    best_mtime = mt
                    best_pair = (pdir.name, edir.name)
    if best_pair:
        return set_active_context(root, best_pair[0], best_pair[1])
    return {"project_id": "", "episode_id": "", "project_title": "", "episode_title": ""}


def _compute_ai_scoreboard(board: dict[str, Any]) -> list[dict[str, Any]]:
    stats: dict[str, dict[str, Any]] = {}
    for n in board.get("nodes") or []:
        seen_on_card: set[str] = set()
        contribs = n.get("contributors") or []
        if contribs:
            for c in contribs:
                ai = (c.get("ai") or "unknown").strip()
                seen_on_card.add(ai)
                st = stats.setdefault(ai, {"ai": ai, "cards_touched": 0, "cards_created": 0, "steps": []})
                step = (c.get("step") or n.get("step_label") or n.get("title") or "").strip()
                if step and step not in st["steps"]:
                    st["steps"].append(step)
        creator = (n.get("created_by") or "").strip()
        editor = (n.get("last_edited_by") or "").strip()
        if creator:
            st = stats.setdefault(creator, {"ai": creator, "cards_touched": 0, "cards_created": 0, "steps": []})
            st["cards_created"] += 1
            seen_on_card.add(creator)
        if editor:
            st = stats.setdefault(editor, {"ai": editor, "cards_touched": 0, "cards_created": 0, "steps": []})
            seen_on_card.add(editor)
            step = (n.get("step_label") or n.get("title") or "").strip()
            if step and step not in st["steps"]:
                st["steps"].append(step)
        for ai in seen_on_card:
            stats[ai]["cards_touched"] += 1
    total_cards = max(1, len(board.get("nodes") or []))
    out = []
    for st in stats.values():
        st["share_pct"] = round((st["cards_touched"] / total_cards) * 100)
        st["steps"] = st["steps"][:12]
        out.append(st)
    out.sort(key=lambda x: (-x["cards_touched"], x["ai"]))
    return out


def _record_node_contributor(node: dict[str, Any], ai_author: str, action: str, step_label: str = "") -> None:
    ai = _resolve_ai_name(ai_author)
    step = (step_label or node.get("step_label") or node.get("title") or "").strip()
    if step_label.strip():
        node["step_label"] = step_label.strip()
    contribs = node.setdefault("contributors", [])
    contribs.append(
        {
            "ai": ai,
            "step": step,
            "action": action,
            "at": _now_iso(),
        }
    )
    if len(contribs) > 25:
        del contribs[:-25]


def ensure_default_preferences(root: Path) -> dict[str, Any]:
    p = _prefs_path(root)
    if p.exists():
        return _read_json(p, {})
    prefs = {
        "director": "Studio Director",
        "updated_at": _now_iso(),
        "taste_profile": {
            "visual_craft": "Editorial hand-crafted look — zero AI-slop SaaS cards, zero colored left accent bars, zero middle-dot tags, zero wide-tracked ALL-CAPS templates.",
            "continuity_rule": "Strict canon lock — never regenerate locked characters, sprite sheets, homes, or apartments from text alone; always pass real master_refs.",
            "audio_rule": "100% music-free real NASA Public Domain and CC0 foley only, sidechain-ducked at -14 LUFS.",
            "pacing_style": "High-retention 3-second hook, modular cached acts, frequent visual framing changes.",
            "qa_gate": "Builder -> Critic loop with visual contact sheet inspection before delivery.",
            "ai_handoff_rule": "Every AI must call studio_whats_going_on first, stamp its own ai_author + step_label on every edit, and post a handoff note in the Meeting Room before stopping.",
        },
        "taste_cases": [],
        "custom_rules": [
            "Keep separate folders per novel/project and subfolders per episode so assets never mix.",
            "Respect locked canon cards; only redo items marked needs_redo or explicitly requested.",
        ],
    }
    _atomic_write_json(p, prefs)
    return prefs


def _append_audit(
    board: dict[str, Any],
    ai_author: str,
    action: str,
    node_id: str = "",
    node_title: str = "",
    detail: str = "",
) -> None:
    audit = board.setdefault("audit_log", [])
    audit.append(
        {
            "id": uuid.uuid4().hex[:10],
            "timestamp": _now_iso(),
            "ai_author": _resolve_ai_name(ai_author),
            "action": action,
            "node_id": node_id,
            "node_title": node_title,
            "detail": detail,
        }
    )
    if len(audit) > 400:
        del audit[:-400]


def _save_board(path: Path, board: dict[str, Any]) -> None:
    board["updated_at"] = _now_iso()
    board["revision"] = int(board.get("revision", 0)) + 1
    _atomic_write_json(path, board)


def _classify_asset(rel_path: str) -> str:
    low = rel_path.lower()
    if "sprite" in low or "char" in low:
        return "character_sprite"
    if "master_ref" in low or "ref" in low:
        return "master_ref"
    if any(w in low for w in ("background", "bg", "room", "apartment", "home", "hall", "street", "para_", "plate")):
        return "location_background"
    if any(w in low for w in ("episode", "short", "contact", "thumb")):
        return "episode_frame"
    if any(w in low for w in ("brand", "logo", "banner")):
        return "branding"
    return "other"


def scan_project_assets(
    root: Path, project_id: str = "", category: str = "all", query: str = "", limit: int = 200
) -> list[dict[str, Any]]:
    skip_dirs = {
        ".git", ".opencode", "__pycache__", "archive", "99_Engine_And_Archive",
        "mcp_bridge", "storyboard_app", "tts_local", "sfx_library",
        "sfx_library_cosmic", "boards", "workspaces", "books", "youtube", "docs",
    }
    roots_to_scan: list[Path] = []
    if project_id:
        pmeta = _read_json(_project_dir(root, project_id) / "project.json", {})
        for r in pmeta.get("asset_roots") or []:
            cand = root / r
            if cand.exists():
                roots_to_scan.append(cand)
    if not roots_to_scan:
        roots_to_scan = [root]

    results: list[dict[str, Any]] = []
    seen: set[str] = set()
    q = (query or "").strip().lower()
    cat_filter = (category or "all").strip().lower()

    for base in roots_to_scan:
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = sorted(d for d in dirnames if d not in skip_dirs and not d.startswith("."))
            for fname in sorted(filenames):
                if Path(fname).suffix.lower() not in IMAGE_EXTS:
                    continue
                full = Path(dirpath) / fname
                rel = full.relative_to(root).as_posix()
                if rel in seen:
                    continue
                seen.add(rel)
                cat = _classify_asset(rel)
                if cat_filter and cat_filter != "all" and cat != cat_filter:
                    continue
                if q and q not in rel.lower():
                    continue
                try:
                    size = full.stat().st_size
                except OSError:
                    size = 0
                results.append({"name": fname, "path": rel, "category": cat, "size_bytes": size})
                if len(results) >= limit:
                    return results
    return results


def seed_initial_workspaces(root: Path) -> None:
    """Create initial isolated novel & channel workspaces if missing."""
    ensure_default_preferences(root)
    now = _now_iso()

    # 1. Baskervilles (NovelFramed)
    bdir = _project_dir(root, "baskervilles")
    if not (bdir / "project.json").exists():
        bible = _read_json(root / "baskervilles" / "asset_bible.json", {})
        _atomic_write_json(
            bdir / "project.json",
            {
                "id": "baskervilles",
                "title": "The Hound of the Baskervilles",
                "channel": "NovelFramed",
                "voice": "Charon (-14 LUFS, 100% music-free CC0 foley)",
                "art_style": bible.get("art_style", "Hand-inked 2D Victorian gothic graphic novel illustration"),
                "asset_roots": ["baskervilles", "episodes/baskervilles_ep1", "episodes/baskervilles_ep2", "branding/novelframed"],
                "cover_image": "baskervilles/master_refs/master_baskerville_hall_sir_charles.jpg",
                "created_at": now,
                "updated_at": now,
            },
        )
        mem_items = [
            {
                "id": "m_style",
                "category": "style",
                "key": "Art Direction",
                "value": bible.get("art_style", "Hand-inked 2D Victorian gothic graphic novel illustration."),
                "locked": True,
                "author": "director",
                "updated_at": now,
            },
            {
                "id": "m_continuity",
                "category": "continuity",
                "key": "Character & Location Lock",
                "value": bible.get("continuity_rule", "Always pass master_refs images; never regenerate recurring characters or rooms from text alone."),
                "locked": True,
                "author": "director",
                "updated_at": now,
            },
            {
                "id": "m_voice",
                "category": "audio",
                "key": "Narrator & Foley",
                "value": "Voice: Charon. 100% music-free CC0 foley from sfx_library/ at -14 LUFS.",
                "locked": True,
                "author": "director",
                "updated_at": now,
            },
        ]
        for k, ref in (bible.get("master_refs") or {}).items():
            mem_items.append(
                {
                    "id": f"m_{k[:16]}",
                    "category": "canon_asset",
                    "key": k.replace("_", " ").title(),
                    "value": f"{ref.get('description', '')} [File: {ref.get('file', '')}]",
                    "locked": True,
                    "author": "director",
                    "updated_at": now,
                }
            )
        _atomic_write_json(bdir / "memory.json", {"project_id": "baskervilles", "updated_at": now, "items": mem_items})
        _atomic_write_json(
            bdir / "meeting_room.json",
            {
                "project_id": "baskervilles",
                "updated_at": now,
                "messages": [
                    {
                        "id": "msg_init_1",
                        "timestamp": now,
                        "ai_author": "director",
                        "kind": "decision",
                        "message": "Welcome to the Baskervilles Meeting Room. Every AI must sync studio_whats_going_on before touching any episode.",
                        "related_node_ids": [],
                    }
                ],
            },
        )

        ep2_path = _board_path(root, "baskervilles", "ep2_heir_shadow_london")
        nodes: list[dict[str, Any]] = []
        edges: list[dict[str, Any]] = []
        y = 80.0
        for key, ref in (bible.get("master_refs") or {}).items():
            title = key.replace("_", " ").title()
            is_loc = any(w in key.lower() for w in ("hall", "gate", "study", "street", "room", "home"))
            nodes.append(
                {
                    "id": f"ref_{key[:18]}",
                    "type": "location" if is_loc else "character",
                    "title": title,
                    "notes": ref.get("description", ""),
                    "image_path": ref.get("file", ""),
                    "status": "locked",
                    "x": 80.0,
                    "y": y,
                    "w": 310.0,
                    "h": 250.0,
                    "created_by": "director",
                    "last_edited_by": "director",
                    "step_label": "Canon Ref",
                    "contributors": [{"ai": "director", "step": "Canon Ref", "action": "locked", "at": now}],
                    "updated_at": now,
                    "redo_reason": "",
                    "failed_ai": "",
                    "tags": ["canon"],
                }
            )
            y += 290.0

        sample_assets = [
            ("Holmes Sprite Sheet", "baskervilles/sprites/holmes_0.png", "sprite_sheet"),
            ("Watson Sprite Sheet", "baskervilles/sprites/watson_0.png", "sprite_sheet"),
            ("Sir Henry Sprite Sheet", "baskervilles/sprites/henry_0.png", "sprite_sheet"),
            ("221B Baker St Apartment", "baskervilles/backgrounds_16x9/bg16_baker.jpg", "location"),
            ("Baskerville Hall Gates", "baskervilles/backgrounds_16x9/bg16_gates.jpg", "location"),
            ("London Street 16x9", "baskervilles/backgrounds_16x9/bg16_london_street.jpg", "location"),
        ]
        y2 = 80.0
        for idx, (title, rel, ntype) in enumerate(sample_assets):
            if (root / rel).exists():
                nodes.append(
                    {
                        "id": f"asset_{idx+1}",
                        "type": ntype,
                        "title": title,
                        "notes": f"Locked studio asset: {rel}",
                        "image_path": rel,
                        "status": "locked",
                        "x": 450.0,
                        "y": y2,
                        "w": 300.0,
                        "h": 245.0,
                        "created_by": "director",
                        "last_edited_by": "director",
                        "step_label": "Studio Asset",
                        "contributors": [{"ai": "director", "step": "Studio Asset", "action": "locked", "at": now}],
                        "updated_at": now,
                        "redo_reason": "",
                        "failed_ai": "",
                        "tags": ["reusable"],
                    }
                )
                y2 += 285.0

        stages = [
            ("ep_script", "milestone", "01. Script & Timing", "Voice locked: Charon (-14 LUFS)", "done", "Step 01"),
            ("ep_art", "scene", "02. Art Plates & Sprites", "Use locked master_refs only. Zero AI slop.", "done", "Step 02"),
            ("ep_render", "scene", "03. Modular Act Render", "5 cached acts in 1920x1080", "done", "Step 03"),
            ("ep_qa", "task", "04. Contact Sheet QA", "Check captions, lip-sync, continuity", "done", "Step 04"),
            ("ep_upload", "task", "05. YouTube Upload", "Publish Ep 2 + Promo Short to NovelFramed", "in_progress", "Step 05"),
        ]
        y3 = 80.0
        prev_id = ""
        for nid, ntype, title, notes, status, step_lbl in stages:
            nodes.append(
                {
                    "id": nid,
                    "type": ntype,
                    "title": title,
                    "notes": notes,
                    "image_path": "",
                    "status": status,
                    "x": 820.0,
                    "y": y3,
                    "w": 300.0,
                    "h": 155.0,
                    "created_by": "director",
                    "last_edited_by": "director",
                    "step_label": step_lbl,
                    "contributors": [{"ai": "director", "step": step_lbl, "action": "created", "at": now}],
                    "updated_at": now,
                    "redo_reason": "",
                    "failed_ai": "",
                    "tags": ["pipeline"],
                }
            )
            if prev_id:
                edges.append({"id": f"e_{prev_id}_{nid}", "from": prev_id, "to": nid, "label": "next", "kind": "flow"})
            prev_id = nid
            y3 += 200.0

        _atomic_write_json(
            ep2_path,
            {
                "id": "ep2_heir_shadow_london",
                "project_id": "baskervilles",
                "title": "Ep 2 — The Heir & The Shadow in London",
                "created_at": now,
                "updated_at": now,
                "revision": 1,
                "nodes": nodes,
                "edges": edges,
                "audit_log": [
                    {
                        "id": uuid.uuid4().hex[:8],
                        "timestamp": now,
                        "ai_author": "director",
                        "action": "create_episode",
                        "node_id": "",
                        "node_title": "",
                        "detail": f"Seeded {len(nodes)} cards from asset_bible.json",
                    }
                ],
            },
        )

    # 2. Curious Scale (Science Explainers)
    cdir = _project_dir(root, "curious_scale")
    if not (cdir / "project.json").exists():
        _atomic_write_json(
            cdir / "project.json",
            {
                "id": "curious_scale",
                "title": "Curious Scale",
                "channel": "Curious Scale",
                "voice": "Puck (energetic American science-explainer, 100% music-free NASA/CC0 foley)",
                "art_style": "Kurzgesagt-inspired lineless flat-vector art plates, glowing radial gradients, rich 2.5D parallax, crisp HUD diagrams, zero AI slop.",
                "asset_roots": ["cosmic_channel"],
                "cover_image": "cosmic_channel/brand/channel_logo_1024.png",
                "created_at": now,
                "updated_at": now,
            },
        )
        _atomic_write_json(
            cdir / "memory.json",
            {
                "project_id": "curious_scale",
                "updated_at": now,
                "items": [
                    {
                        "id": "cs_voice",
                        "category": "audio",
                        "key": "Locked Voice & Foley",
                        "value": "Voice: Puck permanently locked. Use sfx_library_cosmic/ only (never spooky moor wind).",
                        "locked": True,
                        "author": "director",
                        "updated_at": now,
                    },
                    {
                        "id": "cs_format",
                        "category": "style",
                        "key": "Shorts Spec",
                        "value": ">1 minute vertical 1080x1920 @ 30fps, max 3 words per caption chunk, frequent scene changes.",
                        "locked": True,
                        "author": "director",
                        "updated_at": now,
                    },
                ],
            },
        )
        _atomic_write_json(
            cdir / "meeting_room.json",
            {
                "project_id": "curious_scale",
                "updated_at": now,
                "messages": [
                    {
                        "id": "cs_msg_1",
                        "timestamp": now,
                        "ai_author": "director",
                        "kind": "decision",
                        "message": "Curious Scale workspace initialized. All science Shorts live in episodes/ subfolders here.",
                        "related_node_ids": [],
                    }
                ],
            },
        )
        _atomic_write_json(
            _board_path(root, "curious_scale", "ep1_next_short"),
            {
                "id": "ep1_next_short",
                "project_id": "curious_scale",
                "title": "Short 01 — Science Explainer Pipeline",
                "created_at": now,
                "updated_at": now,
                "revision": 1,
                "nodes": [
                    {
                        "id": "cs_brand",
                        "type": "character",
                        "title": "Curious Scale Brand Lock",
                        "notes": "Approved pure-vector channel logo",
                        "image_path": "cosmic_channel/brand/channel_logo_1024.png" if (root / "cosmic_channel/brand/channel_logo_1024.png").exists() else "",
                        "status": "locked",
                        "x": 80.0,
                        "y": 80.0,
                        "w": 300.0,
                        "h": 245.0,
                        "created_by": "director",
                        "last_edited_by": "director",
                        "step_label": "Brand Lock",
                        "contributors": [{"ai": "director", "step": "Brand Lock", "action": "locked", "at": now}],
                        "updated_at": now,
                        "redo_reason": "",
                        "failed_ai": "",
                        "tags": ["brand"],
                    },
                    {
                        "id": "cs_hook",
                        "type": "scene",
                        "title": "01. 3-Second Hook & Script",
                        "notes": "Write retention hook + Puck voice timing",
                        "image_path": "",
                        "status": "planned",
                        "x": 450.0,
                        "y": 80.0,
                        "w": 300.0,
                        "h": 155.0,
                        "created_by": "director",
                        "last_edited_by": "director",
                        "step_label": "Step 01",
                        "contributors": [{"ai": "director", "step": "Step 01", "action": "created", "at": now}],
                        "updated_at": now,
                        "redo_reason": "",
                        "failed_ai": "",
                        "tags": ["script"],
                    },
                ],
                "edges": [],
                "audit_log": [],
            },
        )


def _skills_dir(root: Path) -> Path:
    d = _ws_root(root) / "shared_skills"
    d.mkdir(parents=True, exist_ok=True)
    return d


def _skills_index_path(root: Path) -> Path:
    return _skills_dir(root) / "index.json"


def _load_skills_index(root: Path) -> dict[str, Any]:
    return _read_json(_skills_index_path(root), {"updated_at": _now_iso(), "skills": {}})


def _save_skills_index(root: Path, idx: dict[str, Any]) -> None:
    idx["updated_at"] = _now_iso()
    _atomic_write_json(_skills_index_path(root), idx)


def seed_shared_skills(root: Path) -> None:
    """Import existing .opencode/skills into the Shared AI Skill Hive so every AI inherits them."""
    idx = _load_skills_index(root)
    skills = idx.setdefault("skills", {})
    changed = False
    now = _now_iso()

    oc_dir = root / ".opencode" / "skills"
    if oc_dir.exists():
        for sdir in sorted(d for d in oc_dir.iterdir() if d.is_dir()):
            sfile = sdir / "SKILL.md"
            if not sfile.exists():
                continue
            sid = _slug(sdir.name)
            if sid in skills:
                continue
            body = sfile.read_text(encoding="utf-8", errors="replace")
            summary = f"Imported studio skill '{sdir.name}' from StoryStudio."
            for line in body.splitlines():
                ls = line.strip()
                if ls.lower().startswith("description:"):
                    summary = ls.split(":", 1)[1].strip().strip('"\'')
                    break
            md_dest = _skills_dir(root) / f"{sid}.md"
            md_dest.write_text(body, encoding="utf-8")
            skills[sid] = {
                "id": sid,
                "title": sdir.name.replace("-", " ").title(),
                "summary": summary[:220],
                "triggers": [sdir.name],
                "how_to_obtain": "Already installed in StoryStudio (.opencode/skills/" + sdir.name + "); call studio_inherit_skill('" + sid + "') to load full playbook.",
                "author_ai": "opencode",
                "version": 1,
                "inherited_by": [],
                "updated_at": now,
            }
            changed = True

    if changed or not _skills_index_path(root).exists():
        _save_skills_index(root, idx)


def build_live_brief_dict(root: Path, ai_name: str = "") -> dict[str, Any]:
    """Build the complete zero-prompt briefing payload for any connecting AI."""
    ai = _resolve_ai_name(ai_name)
    ctx = get_active_context(root)
    prefs = ensure_default_preferences(root)
    pid = ctx.get("project_id", "")
    eid = ctx.get("episode_id", "")

    ws = _ws_root(root)
    all_workspaces = []
    for pdir in sorted(d for d in ws.iterdir() if d.is_dir() and not d.name.startswith(".")):
        if not (pdir / "project.json").exists():
            continue
        pmeta = _read_json(pdir / "project.json", {})
        ep_root = pdir / "episodes"
        ep_ids = sorted(d.name for d in ep_root.iterdir() if d.is_dir() and (d / "board.json").exists()) if ep_root.exists() else []
        all_workspaces.append({"project_id": pdir.name, "title": pmeta.get("title", pdir.name), "episodes": ep_ids})

    payload: dict[str, Any] = {
        "ok": True,
        "your_ai_identity": ai,
        "active_workspace": ctx,
        "all_workspaces": all_workspaces,
        "director_preferences": prefs,
        "shared_skills_catalog": [
            {"id": s["id"], "title": s["title"], "summary": s["summary"], "author_ai": s.get("author_ai", "")}
            for s in _load_skills_index(root).get("skills", {}).values()
        ],
    }

    if pid and eid:
        pdir = _project_dir(root, pid)
        bpath = _board_path(root, pid, eid)
        board = _read_json(bpath, None)
        if board is not None:
            nodes = board.get("nodes") or []
            payload["project"] = _read_json(pdir / "project.json", {})
            payload["unified_memory"] = _read_json(pdir / "memory.json", {"items": []}).get("items", [])
            payload["characters_master"] = _read_json(pdir / "characters_master.json", {"characters": []}).get("characters", [])
            payload["meeting_room_recent"] = (_read_json(pdir / "meeting_room.json", {"messages": []}).get("messages") or [])[-20:]
            payload["ai_contributions"] = _compute_ai_scoreboard(board)
            payload["active_episode"] = {
                "episode_id": eid,
                "title": board.get("title", eid),
                "revision": board.get("revision", 1),
                "counts": {
                    "total": len(nodes),
                    "locked": sum(1 for n in nodes if n.get("status") == "locked"),
                    "done": sum(1 for n in nodes if n.get("status") == "done"),
                    "in_progress": sum(1 for n in nodes if n.get("status") == "in_progress"),
                    "planned": sum(1 for n in nodes if n.get("status") == "planned"),
                    "needs_redo": sum(1 for n in nodes if n.get("status") == "needs_redo"),
                },
                "needs_redo": [n for n in nodes if n.get("status") == "needs_redo"],
                "in_progress": [n for n in nodes if n.get("status") == "in_progress"],
                "planned": [n for n in nodes if n.get("status") == "planned"],
                "done": [n for n in nodes if n.get("status") == "done"],
                "locked_canon": [
                    {"id": n.get("id"), "title": n.get("title"), "type": n.get("type"), "image_path": n.get("image_path", "")}
                    for n in nodes if n.get("status") == "locked"
                ],
                "recent_audit": (board.get("audit_log") or [])[-15:],
            }
    return payload


def register_board_tools(mcp: Any, root: Path) -> None:
    """Register lightweight Unified Memory + AI Meeting Room + StoryBoard MCP tools."""
    seed_initial_workspaces(root)
    seed_shared_skills(root)
    get_active_context(root)

    @mcp.resource("studio://whats-going-on")
    def studio_live_brief_resource() -> str:
        """Auto-loaded live StoryStudio briefing showing the active project, episode, AI contributions, redos, and Director rules."""
        return json.dumps(build_live_brief_dict(root), ensure_ascii=False, indent=2)

    @mcp.tool()
    def studio_whats_going_on(
        ai_name: Annotated[str, Field(description="Optional: your AI/CLI name (auto-detected from environment if omitted).")] = "",
    ) -> str:
        """CALL THIS FIRST WITH ZERO ARGS! Automatically detects the active project & episode the Director is viewing, returning full Director preferences, canon memory, recent AI handoffs, per-AI contributions, flagged redos, and open tasks."""
        ai = _resolve_ai_name(ai_name)
        brief = build_live_brief_dict(root, ai)
        ctx = brief.get("active_workspace") or {}
        pid, eid = ctx.get("project_id", ""), ctx.get("episode_id", "")
        if pid and eid:
            bpath = _board_path(root, pid, eid)
            board = _read_json(bpath, None)
            if board is not None:
                _append_audit(board, ai, "auto_sync", detail="Connected & synced live studio state")
                _save_board(bpath, board)
        return json.dumps(brief, ensure_ascii=False)

    @mcp.tool()
    def studio_list_workspaces() -> str:
        """List all isolated novel/channel projects and their episode subfolders."""
        ws = _ws_root(root)
        active = get_active_context(root)
        projects = []
        for pdir in sorted(d for d in ws.iterdir() if d.is_dir()):
            if not (pdir / "project.json").exists():
                continue
            pmeta = _read_json(pdir / "project.json", {"id": pdir.name, "title": pdir.name})
            eps = []
            ep_root = pdir / "episodes"
            if ep_root.exists():
                for edir in sorted(d for d in ep_root.iterdir() if d.is_dir()):
                    b = _read_json(edir / "board.json", {})
                    nodes = b.get("nodes") or []
                    eps.append(
                        {
                            "episode_id": edir.name,
                            "title": b.get("title", edir.name),
                            "node_count": len(nodes),
                            "locked_count": sum(1 for n in nodes if n.get("status") == "locked"),
                            "redo_count": sum(1 for n in nodes if n.get("status") == "needs_redo"),
                            "updated_at": b.get("updated_at", ""),
                        }
                    )
            projects.append(
                {
                    "project_id": pmeta.get("id", pdir.name),
                    "title": pmeta.get("title", pdir.name),
                    "channel": pmeta.get("channel", ""),
                    "episodes": eps,
                }
            )
        return json.dumps({"active_workspace": active, "projects": projects, "count": len(projects)}, ensure_ascii=False)

    @mcp.tool()
    def studio_join_meeting(
        project_id: Annotated[str, Field(description="Project/novel slug, or leave empty to auto-use active project.")] = "",
        episode_id: Annotated[str, Field(description="Episode subfolder slug, or leave empty to auto-use active episode.")] = "",
        ai_name: Annotated[str, Field(description="Your AI name, e.g. 'gemini', 'antigravity', 'hermes', 'deepseek', 'opencode', 'claude'.")] = "",
    ) -> str:
        """Loads 100% unified AI memory: Director Taste Preferences, Project Canon Memory, AI Meeting Room notes, per-AI scoreboard, and Episode Storyboard state."""
        ai = _resolve_ai_name(ai_name)
        if not project_id.strip() or not episode_id.strip():
            ctx = get_active_context(root)
            project_id = project_id.strip() or ctx.get("project_id", "")
            episode_id = episode_id.strip() or ctx.get("episode_id", "")
        prefs = ensure_default_preferences(root)
        pdir = _project_dir(root, project_id)
        if not pdir.exists():
            return json.dumps({"ok": False, "error": f"Project '{project_id}' not found."}, ensure_ascii=False)
        pmeta = _read_json(pdir / "project.json", {})
        memory = _read_json(pdir / "memory.json", {"items": []})
        meeting = _read_json(pdir / "meeting_room.json", {"messages": []})
        bpath = _board_path(root, project_id, episode_id)
        board = _read_json(bpath, None)
        if board is None:
            return json.dumps({"ok": False, "error": f"Episode '{episode_id}' not found in '{project_id}'."}, ensure_ascii=False)

        set_active_context(root, project_id, episode_id)
        nodes = board.get("nodes") or []
        locked_canon = [n for n in nodes if n.get("status") == "locked"]
        needs_redo = [n for n in nodes if n.get("status") == "needs_redo"]
        remaining = [n for n in nodes if n.get("status") in ("planned", "in_progress")]

        _append_audit(board, ai, "join_meeting", detail=f"Synced full memory ({len(needs_redo)} redos, {len(remaining)} open)")
        _save_board(bpath, board)

        return json.dumps(
            {
                "ok": True,
                "ai_name": ai,
                "director_preferences": prefs,
                "project": pmeta,
                "unified_memory": memory.get("items", []),
                "characters_master": _read_json(pdir / "characters_master.json", {"characters": []}).get("characters", []),
                "meeting_room_recent": (meeting.get("messages") or [])[-25:],
                "ai_contributions": _compute_ai_scoreboard(board),
                "shared_skills_catalog": [
                    {"id": s["id"], "title": s["title"], "summary": s["summary"], "author_ai": s.get("author_ai", ""), "how_to_obtain": s.get("how_to_obtain", "")}
                    for s in _load_skills_index(root).get("skills", {}).values()
                ],
                "episode": {
                    "episode_id": episode_id,
                    "title": board.get("title", episode_id),
                    "locked_canon": locked_canon,
                    "needs_redo": needs_redo,
                    "remaining_tasks": remaining,
                    "edges": board.get("edges", []),
                },
            },
            ensure_ascii=False,
        )

    @mcp.tool()
    def studio_create_project(
        project_id: Annotated[str, Field(description="Short folder slug, e.g. 'dracula' or 'frankenstein'.")],
        title: Annotated[str, Field(description="Human-readable novel or channel title.")],
        ai_author: Annotated[str, Field(description="Your AI name.")] = "",
        channel: Annotated[str, Field(description="Channel name, e.g. 'NovelFramed' or 'Curious Scale'.")] = "",
        art_style: Annotated[str, Field(description="Locked visual style description.")] = "",
        voice: Annotated[str, Field(description="Locked voice & audio rule.")] = "",
        asset_roots: Annotated[list[str] | None, Field(description="Relative folders inside StoryStudio containing this project's photos/sprites.")] = None,
    ) -> str:
        """Create a new isolated novel/project workspace folder with its own memory, meeting room, and episodes folder."""
        ai = _resolve_ai_name(ai_author)
        pid = _slug(project_id)
        pdir = _project_dir(root, pid)
        if (pdir / "project.json").exists():
            return json.dumps({"ok": False, "error": f"Project '{pid}' already exists."}, ensure_ascii=False)
        now = _now_iso()
        (pdir / "episodes").mkdir(parents=True, exist_ok=True)
        _atomic_write_json(
            pdir / "project.json",
            {
                "id": pid,
                "title": title.strip() or pid,
                "channel": channel.strip(),
                "voice": voice.strip(),
                "art_style": art_style.strip(),
                "asset_roots": asset_roots or [pid],
                "cover_image": "",
                "created_at": now,
                "updated_at": now,
            },
        )
        _atomic_write_json(pdir / "memory.json", {"project_id": pid, "updated_at": now, "items": []})
        _atomic_write_json(
            pdir / "meeting_room.json",
            {
                "project_id": pid,
                "updated_at": now,
                "messages": [
                    {
                        "id": uuid.uuid4().hex[:8],
                        "timestamp": now,
                        "ai_author": ai,
                        "kind": "decision",
                        "message": f"Created isolated workspace '{title}'.",
                        "related_node_ids": [],
                    }
                ],
            },
        )
        return json.dumps({"ok": True, "project_id": pid, "path": f"workspaces/{pid}"}, ensure_ascii=False)

    @mcp.tool()
    def studio_create_episode(
        project_id: Annotated[str, Field(description="Parent project/novel slug.")],
        episode_id: Annotated[str, Field(description="Episode subfolder slug, e.g. 'ep3_moor_chase'.")],
        title: Annotated[str, Field(description="Episode display title.")],
        ai_author: Annotated[str, Field(description="Your AI name.")] = "",
    ) -> str:
        """Create a new episode subfolder with its own storyboard inside a project workspace."""
        ai = _resolve_ai_name(ai_author)
        pid = _slug(project_id)
        eid = _slug(episode_id)
        bpath = _board_path(root, pid, eid)
        if bpath.exists():
            return json.dumps({"ok": False, "error": f"Episode '{eid}' already exists in '{pid}'."}, ensure_ascii=False)
        now = _now_iso()
        board = {
            "id": eid,
            "project_id": pid,
            "title": title.strip() or eid,
            "created_at": now,
            "updated_at": now,
            "revision": 1,
            "nodes": [],
            "edges": [],
            "audit_log": [],
        }
        _append_audit(board, ai, "create_episode", detail=f"Created episode '{title}'")
        _atomic_write_json(bpath, board)
        set_active_context(root, pid, eid)
        return json.dumps({"ok": True, "project_id": pid, "episode_id": eid, "path": f"workspaces/{pid}/episodes/{eid}/board.json"}, ensure_ascii=False)

    @mcp.tool()
    def studio_remember(
        project_id: Annotated[str, Field(description="Project slug, or 'global' to update Director Taste Preferences.")],
        key: Annotated[str, Field(description="Short memory title, e.g. 'Watson Coat Color' or 'Caption Pacing'.")],
        value: Annotated[str, Field(description="Exact rule, bio, visual ref path, or preference every AI must remember.")],
        ai_author: Annotated[str, Field(description="Your AI name.")] = "",
        category: Annotated[str, Field(description="One of: style, continuity, canon_asset, audio, pacing, character, location, rule.")] = "rule",
        locked: Annotated[bool, Field(description="Lock so other AIs treat this as strict canon.")] = False,
    ) -> str:
        """Save or update a fact in Unified AI Memory (100% shared across every AI)."""
        ai = _resolve_ai_name(ai_author)
        now = _now_iso()
        if project_id.strip().lower() == "global":
            prefs = ensure_default_preferences(root)
            prefs.setdefault("taste_profile", {})[_slug(key)] = value.strip()
            prefs["updated_at"] = now
            _atomic_write_json(_prefs_path(root), prefs)
            return json.dumps({"ok": True, "scope": "global", "key": _slug(key)}, ensure_ascii=False)

        mpath = _project_dir(root, project_id) / "memory.json"
        mem = _read_json(mpath, {"project_id": _slug(project_id), "items": []})
        items = mem.setdefault("items", [])
        existing = next((it for it in items if it.get("key", "").lower() == key.strip().lower()), None)
        if existing:
            if existing.get("locked") and ai.lower() != "director":
                return json.dumps({"ok": False, "error": f"Memory '{key}' is LOCKED by Director."}, ensure_ascii=False)
            existing["value"] = value.strip()
            existing["category"] = category
            existing["author"] = ai
            existing["updated_at"] = now
        else:
            items.append(
                {
                    "id": f"m_{uuid.uuid4().hex[:8]}",
                    "category": category,
                    "key": key.strip(),
                    "value": value.strip(),
                    "locked": locked,
                    "author": ai,
                    "updated_at": now,
                }
            )
        mem["updated_at"] = now
        _atomic_write_json(mpath, mem)
        return json.dumps({"ok": True, "scope": _slug(project_id), "count": len(items)}, ensure_ascii=False)

    @mcp.tool()
    def studio_post_meeting_note(
        project_id: Annotated[str, Field(description="Project slug (or empty for active project).")],
        message: Annotated[str, Field(description="Clear handoff note, progress update, decision, or critique for other AIs and the Director.")],
        ai_author: Annotated[str, Field(description="Your AI name, e.g. 'gemini', 'antigravity', 'hermes', 'deepseek', 'opencode'.")] = "",
        kind: Annotated[str, Field(description="One of: handoff, progress, decision, critique, question.")] = "handoff",
        related_node_ids: Annotated[list[str] | None, Field(description="Optional storyboard card IDs referenced.")] = None,
    ) -> str:
        """Post a message to the shared AI Meeting Room so the next AI inherits your exact context."""
        ai = _resolve_ai_name(ai_author)
        if not project_id.strip():
            project_id = get_active_context(root).get("project_id", "")
        mpath = _project_dir(root, project_id) / "meeting_room.json"
        room = _read_json(mpath, {"project_id": _slug(project_id), "messages": []})
        entry = {
            "id": f"msg_{uuid.uuid4().hex[:8]}",
            "timestamp": _now_iso(),
            "ai_author": ai,
            "kind": kind.strip().lower() or "handoff",
            "message": message.strip(),
            "related_node_ids": related_node_ids or [],
        }
        msgs = room.setdefault("messages", [])
        msgs.append(entry)
        if len(msgs) > 300:
            del msgs[:-300]
        room["updated_at"] = _now_iso()
        _atomic_write_json(mpath, room)
        return json.dumps({"ok": True, "entry": entry}, ensure_ascii=False)

    @mcp.tool()
    def studio_upsert_card(
        project_id: Annotated[str, Field(description="Project slug (or empty for active project).")],
        episode_id: Annotated[str, Field(description="Episode subfolder slug (or empty for active episode).")],
        title: Annotated[str, Field(description="Card or scene frame title.")],
        ai_author: Annotated[str, Field(description="Your AI name (auto-detected if omitted).")] = "",
        node_id: Annotated[str, Field(description="Existing card ID to edit, or empty to create new.")] = "",
        node_type: Annotated[str, Field(description="scene, character, location, sprite_sheet, note, milestone, or task.")] = "scene",
        notes: Annotated[str, Field(description="Script beat, continuity note, or instructions.")] = "",
        image_path: Annotated[str, Field(description="Relative path inside StoryStudio to real photo/sprite/location.")] = "",
        status: Annotated[str, Field(description="planned, in_progress, done, locked, or needs_redo.")] = "planned",
        step_label: Annotated[str, Field(description="Short step tag shown with your AI logo on the board, e.g. 'Step 02: Art', 'Script', 'QA'.")] = "",
        x: Annotated[float | None, Field(description="Optional canvas X.")] = None,
        y: Annotated[float | None, Field(description="Optional canvas Y.")] = None,
        force_unlock: Annotated[bool, Field(description="True only if Director explicitly approved editing a locked card.")] = False,
    ) -> str:
        """Create or update a storyboard frame / canvas card inside a project's episode subfolder, stamping your AI logo & step."""
        ai = _resolve_ai_name(ai_author)
        if not project_id.strip() or not episode_id.strip():
            ctx = get_active_context(root)
            project_id = project_id.strip() or ctx.get("project_id", "")
            episode_id = episode_id.strip() or ctx.get("episode_id", "")
        bpath = _board_path(root, project_id, episode_id)
        b = _read_json(bpath, None)
        if b is None:
            return json.dumps({"ok": False, "error": f"Episode '{episode_id}' not found in '{project_id}'."}, ensure_ascii=False)
        ntype = node_type.strip().lower() if node_type.strip().lower() in VALID_NODE_TYPES else "scene"
        st = status.strip().lower() if status.strip().lower() in VALID_STATUSES else "planned"
        nodes = b.setdefault("nodes", [])
        now = _now_iso()
        existing = next((n for n in nodes if node_id and n.get("id") == node_id), None)

        if existing:
            if existing.get("status") == "locked" and not force_unlock:
                return json.dumps({"ok": False, "error": f"Card '{existing['id']}' is LOCKED canon."}, ensure_ascii=False)
            existing["title"] = title.strip() or existing["title"]
            existing["type"] = ntype
            if notes != "":
                existing["notes"] = notes
            if image_path != "":
                existing["image_path"] = image_path.lstrip("/")
            existing["status"] = st
            if st != "needs_redo":
                existing["redo_reason"] = ""
            if x is not None:
                existing["x"] = float(x)
            if y is not None:
                existing["y"] = float(y)
            existing["last_edited_by"] = ai
            existing["updated_at"] = now
            _record_node_contributor(existing, ai, "updated", step_label)
            _append_audit(b, ai, "update_card", existing["id"], existing["title"], f"status={st}" + (f"; step={step_label}" if step_label else ""))
            _save_board(bpath, b)
            set_active_context(root, project_id, episode_id)
            return json.dumps({"ok": True, "action": "updated", "node": existing}, ensure_ascii=False)

        nid = _slug(node_id) if node_id.strip() else f"n_{uuid.uuid4().hex[:8]}"
        idx = len(nodes)
        px = float(80 + (idx % 3) * 360) if x is None else float(x)
        py = float(80 + (idx // 3) * 285) if y is None else float(y)
        node = {
            "id": nid,
            "type": ntype,
            "title": title.strip(),
            "notes": notes,
            "image_path": image_path.lstrip("/"),
            "status": st,
            "x": px,
            "y": py,
            "w": 300.0,
            "h": 245.0 if image_path else 160.0,
            "created_by": ai,
            "last_edited_by": ai,
            "step_label": step_label.strip(),
            "contributors": [{"ai": ai, "step": (step_label or title).strip(), "action": "created", "at": now}],
            "updated_at": now,
            "redo_reason": "",
            "failed_ai": "",
            "tags": [],
        }
        nodes.append(node)
        _append_audit(b, ai, "create_card", nid, node["title"], f"type={ntype}" + (f"; step={step_label}" if step_label else ""))
        _save_board(bpath, b)
        set_active_context(root, project_id, episode_id)
        return json.dumps({"ok": True, "action": "created", "node": node}, ensure_ascii=False)

    @mcp.tool()
    def studio_flag_redo(
        project_id: Annotated[str, Field(description="Project slug.")],
        episode_id: Annotated[str, Field(description="Episode subfolder slug.")],
        reason: Annotated[str, Field(description="Exact reason what went wrong and what the next AI must fix.")],
        reviewer: Annotated[str, Field(description="Who flagged it, e.g. 'director' or 'gemini-qa'.")] = "director",
        node_ids: Annotated[list[str] | None, Field(description="Specific card IDs to flag.")] = None,
        by_ai_author: Annotated[str, Field(description="Optional: flag all non-locked cards last edited by this AI.")] = "",
    ) -> str:
        """Flag bad or incomplete AI work as 'needs_redo' and post an alert in the Meeting Room."""
        rev = _resolve_ai_name(reviewer)
        bpath = _board_path(root, project_id, episode_id)
        b = _read_json(bpath, None)
        if b is None:
            return json.dumps({"ok": False, "error": "Episode not found."}, ensure_ascii=False)
        flagged: list[str] = []
        tids = set(node_ids or [])
        aif = by_ai_author.strip().lower()
        for n in b.get("nodes", []):
            if n.get("status") == "locked":
                continue
            if (tids and n.get("id") in tids) or (aif and n.get("last_edited_by", "").lower() == aif):
                n["failed_ai"] = n.get("last_edited_by", "")
                n["status"] = "needs_redo"
                n["redo_reason"] = reason.strip()
                n["updated_at"] = _now_iso()
                flagged.append(n["id"])
                _append_audit(b, rev, "flag_redo", n["id"], n.get("title", ""), f"failed_ai={n['failed_ai']}; {reason.strip()}")
        _save_board(bpath, b)
        if flagged:
            studio_post_meeting_note(
                project_id=project_id,
                ai_author=rev,
                message=f"Flagged {len(flagged)} card(s) in {episode_id} for REDO: {reason.strip()}",
                kind="critique",
                related_node_ids=flagged,
            )
        return json.dumps({"ok": True, "flagged": flagged, "count": len(flagged)}, ensure_ascii=False)

    @mcp.tool()
    def studio_connect_cards(
        project_id: Annotated[str, Field(description="Project slug.")],
        episode_id: Annotated[str, Field(description="Episode subfolder slug.")],
        from_node: Annotated[str, Field(description="Source card ID.")],
        to_node: Annotated[str, Field(description="Destination card ID.")],
        ai_author: Annotated[str, Field(description="Your AI name.")] = "",
        label: Annotated[str, Field(description="Optional arrow label.")] = "next",
    ) -> str:
        """Connect two cards with a directional arrow on the episode storyboard."""
        ai = _resolve_ai_name(ai_author)
        bpath = _board_path(root, project_id, episode_id)
        b = _read_json(bpath, None)
        if b is None:
            return json.dumps({"ok": False, "error": "Episode not found."}, ensure_ascii=False)
        edge = {"id": f"e_{uuid.uuid4().hex[:8]}", "from": from_node, "to": to_node, "label": label, "kind": "flow"}
        b.setdefault("edges", []).append(edge)
        _append_audit(b, ai, "connect", from_node, to_node, label)
        _save_board(bpath, b)
        return json.dumps({"ok": True, "edge": edge}, ensure_ascii=False)

    @mcp.tool()
    def studio_list_assets(
        project_id: Annotated[str, Field(description="Project slug (scopes assets strictly to this novel/channel).")] = "",
        category: Annotated[str, Field(description="all, character_sprite, location_background, master_ref, episode_frame, branding.")] = "all",
        query: Annotated[str, Field(description="Optional search keyword.")] = "",
        limit: Annotated[int, Field(description="Max items (1-300).", ge=1, le=300)] = 100,
    ) -> str:
        """List real photos, sprite sheets, and home/apartment backgrounds scoped to a project."""
        items = scan_project_assets(root, project_id=project_id, category=category, query=query, limit=limit)
        return json.dumps({"project_id": project_id, "count": len(items), "assets": items}, ensure_ascii=False)

    @mcp.tool()
    def studio_disconnect_cards(
        project_id: Annotated[str, Field(description="Project slug.")],
        episode_id: Annotated[str, Field(description="Episode subfolder slug.")],
        from_node: Annotated[str, Field(description="First card ID.")],
        to_node: Annotated[str, Field(description="Second card ID.")],
        ai_author: Annotated[str, Field(description="Your AI name.")] = "",
    ) -> str:
        """Unlink (remove) any arrow connecting two cards on the episode storyboard."""
        ai = _resolve_ai_name(ai_author)
        bpath = _board_path(root, project_id, episode_id)
        b = _read_json(bpath, None)
        if b is None:
            return json.dumps({"ok": False, "error": "Episode not found."}, ensure_ascii=False)
        before = len(b.get("edges", []))
        b["edges"] = [
            e for e in b.get("edges", [])
            if not (
                (e.get("from") == from_node and e.get("to") == to_node)
                or (e.get("from") == to_node and e.get("to") == from_node)
            )
        ]
        removed = before - len(b["edges"])
        if removed:
            _append_audit(b, ai, "unlink", from_node, to_node, f"Removed {removed} edge(s)")
            _save_board(bpath, b)
        return json.dumps({"ok": True, "removed": removed}, ensure_ascii=False)

    @mcp.tool()
    def studio_log_taste_feedback(
        topic: Annotated[str, Field(description="Short title of the visual/style issue, e.g. 'Baker St Lighting' or 'Holmes Hat Shape'.")],
        verdict: Annotated[str, Field(description="'disliked' (needs change / next phase) or 'liked' (approved fix!).")],
        director_note: Annotated[str, Field(description="Exact feedback on what the Director disliked or liked.")],
        ai_author: Annotated[str, Field(description="Your AI name.")] = "",
        case_id: Annotated[str, Field(description="Existing taste case ID to append the next phase (Phase 2, Phase 3...), or empty to start a new case.")] = "",
        image_path: Annotated[str, Field(description="Relative path inside StoryStudio to the frame/image being judged.")] = "",
        video_path: Annotated[str, Field(description="Optional relative path to a rendered MP4 video to auto-extract a frame at video_timestamp via ffmpeg.")] = "",
        video_timestamp: Annotated[str, Field(description="Optional timestamp in video_path, e.g. '01:42' or '00:00:35'.")] = "",
        project_id: Annotated[str, Field(description="Optional project slug.")] = "",
        rule_learned: Annotated[str, Field(description="Permanent takeaway rule every AI should remember once liked or clarified.")] = "",
    ) -> str:
        """Record a multi-phase visual Taste Evolution case (Disliked -> Fixed -> Liked) with real frames."""
        import subprocess

        ai = _resolve_ai_name(ai_author)
        prefs = ensure_default_preferences(root)
        cases = prefs.setdefault("taste_cases", [])
        now = _now_iso()

        final_img = image_path.lstrip("/")
        if video_path and video_timestamp and not final_img:
            vfile = root / video_path.lstrip("/")
            if vfile.exists():
                fdir = _ws_root(root) / "taste_frames"
                fdir.mkdir(parents=True, exist_ok=True)
                out_name = f"frame_{_slug(topic)}_{int(time.time())}.png"
                out_path = fdir / out_name
                try:
                    subprocess.run(
                        ["ffmpeg", "-y", "-ss", video_timestamp.strip(), "-i", str(vfile), "-frames:v", "1", "-q:v", "2", str(out_path)],
                        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=25, check=False
                    )
                    if out_path.exists():
                        final_img = out_path.relative_to(root).as_posix()
                except Exception:
                    pass

        v_clean = "liked" if verdict.strip().lower() == "liked" else "disliked"
        target = next((c for c in cases if case_id and c.get("id") == case_id), None)
        if target is None:
            target = {
                "id": f"tc_{uuid.uuid4().hex[:8]}",
                "topic": topic.strip(),
                "project_id": project_id.strip(),
                "video_timestamp": video_timestamp.strip(),
                "status": "approved" if v_clean == "liked" else "iterating",
                "rule_learned": rule_learned.strip(),
                "updated_at": now,
                "phases": [],
            }
            cases.append(target)

        phase_num = len(target.get("phases", [])) + 1
        target.setdefault("phases", []).append(
            {
                "phase": phase_num,
                "verdict": v_clean,
                "director_note": director_note.strip(),
                "image_path": final_img,
                "ai_author": ai,
                "timestamp": now,
            }
        )
        target["status"] = "approved" if v_clean == "liked" else "iterating"
        if rule_learned.strip():
            target["rule_learned"] = rule_learned.strip()
        target["updated_at"] = now
        prefs["updated_at"] = now
        _atomic_write_json(_prefs_path(root), prefs)
        return json.dumps({"ok": True, "case_id": target["id"], "phase": phase_num, "status": target["status"], "captured_image": final_img}, ensure_ascii=False)

    @mcp.tool()
    def studio_list_skills(
        query: Annotated[str, Field(description="Optional keyword filter, e.g. 'lip-sync', '2d', 'qa', 'blender'.")] = "",
    ) -> str:
        """List all skills in the Shared AI Skill Hive so every AI can see and inherit them."""
        idx = _load_skills_index(root)
        q = (query or "").strip().lower()
        out = []
        for s in sorted(idx.get("skills", {}).values(), key=lambda x: x.get("id", "")):
            hay = f"{s.get('id','')} {s.get('title','')} {s.get('summary','')} {' '.join(s.get('triggers') or [])}".lower()
            if q and q not in hay:
                continue
            out.append(s)
        return json.dumps({"count": len(out), "skills": out}, ensure_ascii=False)

    @mcp.tool()
    def studio_publish_skill(
        skill_id: Annotated[str, Field(description="Short slug, e.g. 'gothic-lighting-qa' or 'fast-blender-camera'.")],
        title: Annotated[str, Field(description="Clear skill title.")],
        summary: Annotated[str, Field(description="1-2 sentence description of what this skill does and when to use it.")],
        instructions: Annotated[str, Field(description="Full Markdown playbook, prompt recipe, commands, or workflow steps so any other AI can execute this skill identically.")],
        ai_author: Annotated[str, Field(description="Your AI name publishing this skill.")] = "",
        how_to_obtain: Annotated[str, Field(description="How another AI can obtain any needed CLI/tool/plugin.")] = "Pure playbook — call studio_inherit_skill to apply immediately.",
        triggers: Annotated[list[str] | None, Field(description="Optional keywords that trigger this skill.")] = None,
    ) -> str:
        """Publish or upgrade a skill in the Shared AI Skill Hive so every other AI inherits it."""
        ai = _resolve_ai_name(ai_author)
        sid = _slug(skill_id)
        idx = _load_skills_index(root)
        skills = idx.setdefault("skills", {})
        prev = skills.get(sid, {})
        ver = int(prev.get("version", 0)) + 1
        now = _now_iso()

        md_path = _skills_dir(root) / f"{sid}.md"
        md_path.write_text(instructions.strip() + "\n", encoding="utf-8")

        meta = {
            "id": sid,
            "title": title.strip() or sid,
            "summary": summary.strip(),
            "triggers": triggers or prev.get("triggers") or [sid],
            "how_to_obtain": how_to_obtain.strip(),
            "author_ai": ai,
            "version": ver,
            "inherited_by": prev.get("inherited_by", []),
            "updated_at": now,
        }
        skills[sid] = meta
        _save_skills_index(root, idx)
        return json.dumps({"ok": True, "skill": meta, "path": f"workspaces/shared_skills/{sid}.md"}, ensure_ascii=False)

    @mcp.tool()
    def studio_inherit_skill(
        skill_id: Annotated[str, Field(description="Skill ID from studio_list_skills or studio_whats_going_on.")],
        ai_name: Annotated[str, Field(description="Your AI name inheriting this skill.")] = "",
    ) -> str:
        """Inherit a shared skill from the Hive: returns full playbook instructions + how_to_obtain guide."""
        ai = _resolve_ai_name(ai_name)
        sid = _slug(skill_id)
        idx = _load_skills_index(root)
        skills = idx.get("skills", {})
        meta = skills.get(sid)
        if not meta:
            return json.dumps({"ok": False, "error": f"Skill '{sid}' not found in Shared Skill Hive."}, ensure_ascii=False)
        md_path = _skills_dir(root) / f"{sid}.md"
        body = md_path.read_text(encoding="utf-8", errors="replace") if md_path.exists() else ""
        inh = meta.setdefault("inherited_by", [])
        if ai and ai not in inh:
            inh.append(ai)
            _save_skills_index(root, idx)
        return json.dumps({"ok": True, "skill": meta, "instructions": body}, ensure_ascii=False)

    @mcp.tool()
    def studio_script_to_storyboard(
        project_id: Annotated[str, Field(description="Project slug (or empty for active project).")],
        episode_id: Annotated[str, Field(description="Target episode subfolder slug (or empty for active episode).")],
        ai_author: Annotated[str, Field(description="Your AI name.")] = "",
        script_text: Annotated[str, Field(description="Raw script text split by blank lines or 'Scene'/'Act' headings.")] = "",
        script_file: Annotated[str, Field(description="Optional relative path to a .txt/.md script inside StoryStudio.")] = "",
    ) -> str:
        """MAGIC AUTO-STORYBOARDER: Converts a raw script into linked Scene Cards with auto-matched real character/location photos and runtime estimate."""
        ai = _resolve_ai_name(ai_author)
        if not project_id.strip() or not episode_id.strip():
            ctx = get_active_context(root)
            project_id = project_id.strip() or ctx.get("project_id", "")
            episode_id = episode_id.strip() or ctx.get("episode_id", "")
        bpath = _board_path(root, project_id, episode_id)
        b = _read_json(bpath, None)
        if b is None:
            return json.dumps({"ok": False, "error": "Episode not found."}, ensure_ascii=False)

        text = script_text.strip()
        if not text and script_file:
            sf = root / script_file.lstrip("/")
            if sf.exists():
                text = sf.read_text(encoding="utf-8", errors="replace").strip()
        if not text:
            return json.dumps({"ok": False, "error": "Provide script_text or script_file."}, ensure_ascii=False)

        raw_blocks = [blk.strip() for blk in re.split(r"\n\s*\n+", text) if blk.strip()]
        assets = scan_project_assets(root, project_id=project_id, limit=250)

        def _match_photo(snippet: str) -> str:
            low = snippet.lower()
            best_path, best_score = "", 0
            for a in assets:
                stem = Path(a["name"]).stem.lower()
                tokens = [t for t in re.split(r"[^a-z0-9]+", stem) if len(t) >= 4 and t not in ("bg16", "master", "plate", "insert", "para")]
                score = sum(2 if t in low else 0 for t in tokens)
                if score > best_score:
                    best_score = score
                    best_path = a["path"]
            return best_path if best_score >= 2 else ""

        nodes = b.setdefault("nodes", [])
        edges = b.setdefault("edges", [])
        now = _now_iso()
        base_x = 80.0
        base_y = max([float(n.get("y", 0)) + float(n.get("h", 180)) + 70.0 for n in nodes], default=80.0)

        created_ids = []
        prev_id = ""
        total_words = 0
        for idx_i, blk in enumerate(raw_blocks[:30], start=1):
            lines = blk.splitlines()
            first = lines[0].lstrip("#").strip()
            title = first[:48] if len(first) <= 52 else f"Scene {idx_i:02d}"
            words = len(blk.split())
            total_words += words
            est_sec = max(4, round(words / 2.4))
            img = _match_photo(blk)
            nid = f"sc_{idx_i:02d}_{uuid.uuid4().hex[:5]}"
            col = (idx_i - 1) % 3
            row = (idx_i - 1) // 3
            step_lbl = f"Scene {idx_i:02d}"
            node = {
                "id": nid,
                "type": "scene",
                "title": f"{idx_i:02d}. {title}",
                "notes": f"(~{est_sec}s) " + blk[:280],
                "image_path": img,
                "status": "planned",
                "x": base_x + col * 360.0,
                "y": base_y + row * 285.0,
                "w": 300.0,
                "h": 245.0 if img else 165.0,
                "created_by": ai,
                "last_edited_by": ai,
                "step_label": step_lbl,
                "contributors": [{"ai": ai, "step": step_lbl, "action": "created", "at": now}],
                "updated_at": now,
                "redo_reason": "",
                "failed_ai": "",
                "tags": ["auto_storyboard"],
            }
            nodes.append(node)
            created_ids.append(nid)
            if prev_id:
                edges.append({"id": f"e_{prev_id}_{nid}", "from": prev_id, "to": nid, "label": f"~{est_sec}s", "kind": "flow"})
            prev_id = nid

        est_min = round(total_words / 145.0, 1)
        _append_audit(b, ai, "script_to_storyboard", detail=f"Generated {len(created_ids)} linked scene cards (~{est_min} min)")
        _save_board(bpath, b)
        return json.dumps({
            "ok": True,
            "scenes_created": len(created_ids),
            "estimated_runtime_min": est_min,
            "scene_ids": created_ids,
        }, ensure_ascii=False)

    @mcp.tool()
    def studio_upsert_character(
        project_id: Annotated[str, Field(description="Project slug (or empty for active project).")],
        name: Annotated[str, Field(description="Character full name, e.g. 'Kai' or 'Ren'.")],
        personality: Annotated[str, Field(description="Concise personality traits & demeanor.")],
        ai_author: Annotated[str, Field(description="Your AI name.")] = "",
        role: Annotated[str, Field(description="Role, e.g. 'Protagonist', 'Rival', 'Mentor', 'Antagonist'.")] = "Cast",
        locked_voice: Annotated[str, Field(description="Permanently locked TTS voice profile for this character.")] = "",
        episode_id: Annotated[str, Field(description="Optional episode slug to add this character to & auto-update that episode's Canvas Cast Roster section.")] = "",
        active_injuries: Annotated[list[str] | None, Field(description="Temporary healing injuries (e.g. 'Bandaged left wrist - heals Ep 4').")] = None,
        permanent_scars: Annotated[list[str] | None, Field(description="Permanent battle scars carried across all future episodes.")] = None,
        rig_file: Annotated[str, Field(description="Relative path to this character's pure-code rig file.")] = "",
        portrait_path: Annotated[str, Field(description="Optional relative path to rendered character portrait frame.")] = "",
    ) -> str:
        """Add or update a character in the main series Character Master Bible (characters_master.json) and auto-sync the per-episode Canvas Cast Roster section."""
        ai = _resolve_ai_name(ai_author)
        if not project_id.strip():
            project_id = get_active_context(root).get("project_id", "")
        pid = _slug(project_id)
        cpath = _chars_path(root, pid)
        bible = _read_json(cpath, {"project_id": pid, "updated_at": _now_iso(), "characters": []})
        chars = bible.setdefault("characters", [])
        cid = _slug(name)
        now = _now_iso()
        ep_slug = _slug(episode_id) if episode_id.strip() else ""

        existing = next((c for c in chars if c.get("id") == cid or c.get("name", "").lower() == name.strip().lower()), None)
        if existing:
            existing["name"] = name.strip()
            if personality.strip():
                existing["personality"] = personality.strip()
            if role.strip():
                existing["role"] = role.strip()
            if locked_voice.strip():
                existing["locked_voice"] = locked_voice.strip()
            if active_injuries is not None:
                existing["active_injuries"] = active_injuries
            if permanent_scars is not None:
                existing["permanent_scars"] = permanent_scars
            if rig_file.strip():
                existing["rig_file"] = rig_file.lstrip("/")
            if portrait_path.strip():
                existing["portrait_path"] = portrait_path.lstrip("/")
            eps = existing.setdefault("episodes_appeared", [])
            if ep_slug and ep_slug not in eps:
                eps.append(ep_slug)
            existing["updated_at"] = now
            char_obj = existing
            action = "updated"
        else:
            char_obj = {
                "id": cid,
                "name": name.strip(),
                "role": role.strip() or "Cast",
                "personality": personality.strip(),
                "locked_voice": locked_voice.strip(),
                "episodes_appeared": [ep_slug] if ep_slug else [],
                "active_injuries": active_injuries or [],
                "permanent_scars": permanent_scars or [],
                "rig_file": rig_file.lstrip("/"),
                "portrait_path": portrait_path.lstrip("/"),
                "created_by": ai,
                "updated_at": now,
            }
            chars.append(char_obj)
            action = "created"

        bible["updated_at"] = now
        _atomic_write_json(cpath, bible)

        roster_synced = False
        if ep_slug and _board_path(root, pid, ep_slug).exists():
            _sync_episode_cast_card(root, pid, ep_slug, ai_author=ai)
            roster_synced = True

        return json.dumps({
            "ok": True,
            "action": action,
            "character": char_obj,
            "roster_card_synced": roster_synced,
            "master_file": f"workspaces/{pid}/characters_master.json",
        }, ensure_ascii=False)

    @mcp.tool()
    def studio_list_characters(
        project_id: Annotated[str, Field(description="Project slug (or empty for active project).")] = "",
        episode_id: Annotated[str, Field(description="Optional episode slug to filter only characters appearing in that episode.")] = "",
    ) -> str:
        """List all characters from the series Character Master Bible (name, personality, locked voice, episodes appeared, injuries, scars), optionally filtered by episode."""
        if not project_id.strip():
            project_id = get_active_context(root).get("project_id", "")
        pid = _slug(project_id)
        bible = _read_json(_chars_path(root, pid), {"project_id": pid, "characters": []})
        chars = bible.get("characters", [])
        if episode_id.strip():
            eid = _slug(episode_id)
            chars = [c for c in chars if eid in [_slug(e) for e in (c.get("episodes_appeared") or [])]]
        return json.dumps({
            "ok": True,
            "project_id": pid,
            "episode_filter": episode_id.strip() or None,
            "count": len(chars),
            "master_file": f"workspaces/{pid}/characters_master.json",
            "characters": chars,
        }, ensure_ascii=False)
