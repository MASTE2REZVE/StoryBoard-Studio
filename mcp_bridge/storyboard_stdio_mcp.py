#!/usr/bin/env python3
"""Lightweight stdio MCP wrapper for StoryBoard + Unified Studio Memory.

Zero-prompt auto-awareness: every connecting CLI (Anti-Gravity, Hermes,
DeepSeek CLI/CodeWhale, OpenCode, CommandCode, Qwen, Gemini, Claude) receives
live server instructions telling it to call studio_whats_going_on() first and
stamp its exact AI identity + step_label on every edit.
"""

import os
from pathlib import Path
import sys

ROOT = Path("/sdcard/Download/StoryStudio")
sys.path.insert(0, str(ROOT / "mcp_bridge"))

from mcp.server.fastmcp import FastMCP
import board_mcp

_AI_ID = os.environ.get("STORYSTUDIO_AI_NAME", "").strip()
_ID_HINT = f"Your configured AI identity is '{_AI_ID}'." if _AI_ID else "Identify yourself with your real AI/CLI name (e.g. 'gemini', 'antigravity', 'hermes', 'deepseek', 'opencode', 'commandcode', 'claude', 'chatgpt', 'qwen')."

INSTRUCTIONS = (
    "STORYSTUDIO SHARED STUDIO BRAIN — AUTO-SYNC PROTOCOL:\n"
    "1. ZERO-PROMPT AWARENESS: Whenever you start a session or work on any StoryStudio task, "
    "IMMEDIATELY call `studio_whats_going_on()` (zero arguments required) or read resource `studio://whats-going-on`. "
    "It automatically loads the exact project & episode the Director is viewing, all locked canon, Director Taste rules, "
    "recent AI handoffs, flagged redos, and who did which step.\n"
    f"2. IDENTITY & LOGOS: {_ID_HINT} Always stamp `ai_author` and `step_label` (e.g. 'Step 02: Art', 'Script', 'QA') "
    "when calling `studio_upsert_card` so the Director's StoryBoard app shows your exact logo and contribution count on the board.\n"
    "3. HANDOFF: Before ending your turn after making changes, call `studio_post_meeting_note` with what you completed and what is next."
)

mcp = FastMCP("storyboard", instructions=INSTRUCTIONS)
board_mcp.register_board_tools(mcp, ROOT)

if __name__ == "__main__":
    mcp.run(transport="stdio")
