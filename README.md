# StoryBoard Studio (Android App + Built-in MCP Bridge)

A lightweight, AI-native StoryBoard Android app (`v3.1.0`) designed for animated YouTube series and horror/anime storytelling, with built-in **MCP (Model Context Protocol)** power from day one.

## Features
- **Story Writer + Human Acting Chips:** Tap-to-drop acting cues (`[gasp]`, `[sigh]`, `[cough]`, `[stutter]`, `[whisper]`, `[eating chips]`) and asset connectors saved to shared JSON for all connected AIs.
- **Causal Story Flowchart ("Why Everything Happens"):** Visual `Because -> Action` flowchart linking every character decision to its exact reason, editable in-app and readable by AI collaborators.
- **Built-in Watch Player:** Scans `00_WATCH/` and plays finished episode renders directly inside the app.
- **Universal Asset Vault ("Pokédex"):** Searchable studio library across all series (`Humans`, `Creatures`, `Environments`, `FX & Loops`, `Props`) with episode usage and live preview.
- **Built-in MCP Power (`mcp_bridge/`):** Live MCP bridge status check (`http://127.0.0.1:8787/mcp`), one-tap MCP Config JSON copy, and bundled Python MCP server so downloading this repo gives you full AI sync immediately.

## Install
1. Download `storyboard_app/dist/StoryBoard.apk` and install it on Android (API 26+).
2. Grant All Files Access so the app can sync `/sdcard/Download/StoryStudio/`.
3. Optional: Run the bundled `mcp_bridge/storyboard_stdio_mcp.py` (or Termux MCP bridge on port `8787`) to connect Gemini, Claude, OpenCode, or DeepSeek.
