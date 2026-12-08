package com.storystudio.board;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

public class BoardStore {

    public static final String STUDIO_ROOT = "/sdcard/Download/StoryStudio";
    public static final String WORKSPACES_DIR = STUDIO_ROOT + "/workspaces";

    public static class AiStats {
        public String canonicalKey;
        public String displayName;
        public int cardsCreated;
        public int cardsTouched;
        public int doneSteps;
        public int redoCount;
        public int sharePct;
        public List<BoardModels.BoardNode> nodes = new ArrayList<>();
    }

    public static String nowIso() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    public static String slug(String s) {
        if (s == null) return "item_" + System.currentTimeMillis();
        String out = s.trim().toLowerCase(Locale.US).replaceAll("[^a-z0-9_-]+", "_");
        out = out.replaceAll("^_+|_+$", "");
        return out.isEmpty() ? "item_" + System.currentTimeMillis() : out;
    }

    public static File getWorkspacesDir() {
        File d = new File(WORKSPACES_DIR);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File getProjectDir(String projectId) {
        return new File(getWorkspacesDir(), slug(projectId));
    }

    public static File getEpisodeBoardFile(String projectId, String episodeId) {
        return new File(new File(new File(getProjectDir(projectId), "episodes"), slug(episodeId)), "board.json");
    }

    public static File resolveMediaFile(String relPath) {
        if (relPath == null || relPath.trim().isEmpty()) return null;
        String clean = relPath.trim();
        if (clean.startsWith("/")) return new File(clean);
        return new File(STUDIO_ROOT, clean);
    }

    public static void saveActiveContext(String projectId, String episodeId, String projectTitle, String episodeTitle) {
        try {
            JSONObject ctx = new JSONObject();
            ctx.put("project_id", slug(projectId));
            ctx.put("episode_id", slug(episodeId));
            ctx.put("project_title", projectTitle != null ? projectTitle : projectId);
            ctx.put("episode_title", episodeTitle != null ? episodeTitle : episodeId);
            ctx.put("updated_at", nowIso());
            writeJsonObj(new File(getWorkspacesDir(), "active_context.json"), ctx);
        } catch (Exception ignored) {}
    }

    private static JSONObject readJsonObj(File f) {
        if (f == null || !f.exists()) return null;
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
            return new JSONObject(sb.toString());
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean writeJsonObj(File target, JSONObject obj) {
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            File tmp = new File(parent, target.getName() + ".tmp." + System.currentTimeMillis());
            String text = obj.toString(2) + "\n";
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(text.getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            }
            if (!tmp.renameTo(target)) {
                try (FileOutputStream fos = new FileOutputStream(target)) {
                    fos.write(text.getBytes(StandardCharsets.UTF_8));
                }
                tmp.delete();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== PROJECTS & EPISODES ====================

    public static List<BoardModels.ProjectInfo> listProjects() {
        File root = getWorkspacesDir();
        File[] dirs = root.listFiles(File::isDirectory);
        List<BoardModels.ProjectInfo> out = new ArrayList<>();
        if (dirs == null) return out;
        Arrays.sort(dirs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File d : dirs) {
            if (d.getName().startsWith(".") || "shared_skills".equals(d.getName()) || "taste_frames".equals(d.getName())) continue;
            File pFile = new File(d, "project.json");
            if (!pFile.exists()) continue;
            JSONObject po = readJsonObj(pFile);
            BoardModels.ProjectInfo info = (po != null)
                    ? BoardModels.ProjectInfo.fromJson(po, d.getName())
                    : new BoardModels.ProjectInfo();
            if (info.id.isEmpty()) info.id = d.getName();
            if (info.title.isEmpty()) info.title = d.getName();

            File epDir = new File(d, "episodes");
            File[] eps = epDir.listFiles(File::isDirectory);
            if (eps != null) {
                Arrays.sort(eps, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
                for (File e : eps) {
                    if (new File(e, "board.json").exists()) {
                        info.episodeIds.add(e.getName());
                    }
                }
            }
            out.add(info);
        }
        return out;
    }

    public static BoardModels.ProjectInfo createProject(String title, String channel, String assetRoot) {
        String pid = slug(title);
        File pdir = getProjectDir(pid);
        new File(pdir, "episodes").mkdirs();
        String now = nowIso();
        try {
            JSONObject po = new JSONObject();
            po.put("id", pid);
            po.put("title", title.trim());
            po.put("channel", channel != null ? channel.trim() : "");
            po.put("voice", "");
            po.put("art_style", "");
            po.put("cover_image", "");
            JSONArray roots = new JSONArray();
            if (assetRoot != null && !assetRoot.trim().isEmpty()) roots.put(assetRoot.trim());
            else roots.put(pid);
            po.put("asset_roots", roots);
            po.put("created_at", now);
            po.put("updated_at", now);
            writeJsonObj(new File(pdir, "project.json"), po);

            JSONObject mem = new JSONObject();
            mem.put("project_id", pid);
            mem.put("updated_at", now);
            mem.put("items", new JSONArray());
            writeJsonObj(new File(pdir, "memory.json"), mem);

            JSONObject room = new JSONObject();
            room.put("project_id", pid);
            room.put("updated_at", now);
            room.put("messages", new JSONArray());
            writeJsonObj(new File(pdir, "meeting_room.json"), room);
        } catch (Exception ignored) {}
        createEpisode(pid, "Episode 1");
        List<BoardModels.ProjectInfo> all = listProjects();
        for (BoardModels.ProjectInfo p : all) {
            if (p.id.equals(pid)) return p;
        }
        BoardModels.ProjectInfo fallback = new BoardModels.ProjectInfo();
        fallback.id = pid;
        fallback.title = title;
        fallback.episodeIds.add("episode_1");
        return fallback;
    }

    public static BoardModels.Board createEpisode(String projectId, String episodeTitle) {
        String eid = slug(episodeTitle);
        if (getEpisodeBoardFile(projectId, eid).exists()) {
            eid = eid + "_" + (System.currentTimeMillis() % 1000);
        }
        BoardModels.Board b = new BoardModels.Board();
        b.id = eid;
        b.projectId = slug(projectId);
        b.title = episodeTitle.trim();
        b.createdAt = nowIso();
        b.updatedAt = b.createdAt;
        b.revision = 1;
        appendAudit(b, "director", "create_episode", "", "", "Created episode " + b.title);
        saveBoard(b);
        return b;
    }

    public static BoardModels.Board loadBoard(String projectId, String episodeId) {
        JSONObject obj = readJsonObj(getEpisodeBoardFile(projectId, episodeId));
        if (obj == null) return null;
        BoardModels.Board b = BoardModels.Board.fromJson(obj);
        if (b.projectId.isEmpty()) b.projectId = slug(projectId);
        return b;
    }

    public static boolean saveBoard(BoardModels.Board board) {
        if (board == null) return false;
        board.updatedAt = nowIso();
        board.revision += 1;
        try {
            return writeJsonObj(getEpisodeBoardFile(board.projectId, board.id), board.toJson());
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== UNIFIED MEMORY & MEETING ROOM ====================

    public static List<BoardModels.MemoryItem> loadMemory(String projectId) {
        List<BoardModels.MemoryItem> out = new ArrayList<>();
        JSONObject o = readJsonObj(new File(getProjectDir(projectId), "memory.json"));
        if (o == null) return out;
        JSONArray arr = o.optJSONArray("items");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null) out.add(BoardModels.MemoryItem.fromJson(it));
            }
        }
        return out;
    }

    public static void addMemory(String projectId, String key, String value, String category, boolean locked) {
        List<BoardModels.MemoryItem> list = loadMemory(projectId);
        BoardModels.MemoryItem m = new BoardModels.MemoryItem();
        m.id = "m_" + UUID.randomUUID().toString().substring(0, 8);
        m.category = category;
        m.key = key.trim();
        m.value = value.trim();
        m.locked = locked;
        m.author = "director";
        m.updatedAt = nowIso();
        list.add(m);
        try {
            JSONObject root = new JSONObject();
            root.put("project_id", slug(projectId));
            root.put("updated_at", nowIso());
            JSONArray arr = new JSONArray();
            for (BoardModels.MemoryItem it : list) arr.put(it.toJson());
            root.put("items", arr);
            writeJsonObj(new File(getProjectDir(projectId), "memory.json"), root);
        } catch (Exception ignored) {}
    }

    public static List<BoardModels.MeetingMessage> loadMeetingRoom(String projectId) {
        List<BoardModels.MeetingMessage> out = new ArrayList<>();
        JSONObject o = readJsonObj(new File(getProjectDir(projectId), "meeting_room.json"));
        if (o == null) return out;
        JSONArray arr = o.optJSONArray("messages");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null) out.add(BoardModels.MeetingMessage.fromJson(it));
            }
        }
        return out;
    }

    public static void postMeetingMessage(String projectId, String author, String kind, String message) {
        List<BoardModels.MeetingMessage> list = loadMeetingRoom(projectId);
        BoardModels.MeetingMessage m = new BoardModels.MeetingMessage();
        m.id = "msg_" + UUID.randomUUID().toString().substring(0, 8);
        m.timestamp = nowIso();
        m.aiAuthor = author;
        m.kind = kind;
        m.message = message.trim();
        list.add(m);
        try {
            JSONObject root = new JSONObject();
            root.put("project_id", slug(projectId));
            root.put("updated_at", nowIso());
            JSONArray arr = new JSONArray();
            for (BoardModels.MeetingMessage it : list) arr.put(it.toJson());
            root.put("messages", arr);
            writeJsonObj(new File(getProjectDir(projectId), "meeting_room.json"), root);
        } catch (Exception ignored) {}
    }

    // ==================== DIRECTOR TASTE & PREFERENCES ====================

    public static BoardModels.StudioPreferences loadPreferences() {
        JSONObject o = readJsonObj(new File(getWorkspacesDir(), "studio_preferences.json"));
        if (o != null) return BoardModels.StudioPreferences.fromJson(o);
        BoardModels.StudioPreferences p = new BoardModels.StudioPreferences();
        p.updatedAt = nowIso();
        return p;
    }

    public static void savePreferences(BoardModels.StudioPreferences prefs) {
        if (prefs == null) return;
        prefs.updatedAt = nowIso();
        try {
            writeJsonObj(new File(getWorkspacesDir(), "studio_preferences.json"), prefs.toJson());
        } catch (Exception ignored) {}
    }

    // ==================== BOARD HELPERS & AI SCOREBOARD ====================

    public static List<AiStats> computeAiStats(BoardModels.Board board) {
        Map<String, AiStats> map = new LinkedHashMap<>();
        if (board == null) return new ArrayList<>();
        int totalNodes = Math.max(1, board.nodes.size());

        for (BoardModels.BoardNode n : board.nodes) {
            List<String> keys = n.getUniqueContributorKeys();
            String creatorKey = AiBrandKit.canonicalKey(n.createdBy);
            for (String k : keys) {
                AiStats st = map.get(k);
                if (st == null) {
                    AiBrandKit.Brand brand = AiBrandKit.resolve(k);
                    st = new AiStats();
                    st.canonicalKey = k;
                    st.displayName = brand.displayName;
                    map.put(k, st);
                }
                st.cardsTouched++;
                if (k.equals(creatorKey)) st.cardsCreated++;
                if ("done".equals(n.status) || "locked".equals(n.status)) st.doneSteps++;
                if ("needs_redo".equals(n.status) && k.equals(AiBrandKit.canonicalKey(n.failedAi.isEmpty() ? n.lastEditedBy : n.failedAi))) {
                    st.redoCount++;
                }
                st.nodes.add(n);
            }
        }

        List<AiStats> list = new ArrayList<>(map.values());
        for (AiStats st : list) {
            st.sharePct = Math.round((st.cardsTouched * 100f) / totalNodes);
        }
        Collections.sort(list, (a, b) -> {
            int cmp = Integer.compare(b.cardsTouched, a.cardsTouched);
            return cmp != 0 ? cmp : a.displayName.compareToIgnoreCase(b.displayName);
        });
        return list;
    }

    public static void appendAudit(
            BoardModels.Board board, String author, String action,
            String nodeId, String nodeTitle, String detail
    ) {
        BoardModels.AuditEntry e = new BoardModels.AuditEntry();
        e.id = UUID.randomUUID().toString().substring(0, 8);
        e.timestamp = nowIso();
        e.aiAuthor = (author == null || author.trim().isEmpty()) ? "director" : author.trim();
        e.action = action;
        e.nodeId = nodeId != null ? nodeId : "";
        e.nodeTitle = nodeTitle != null ? nodeTitle : "";
        e.detail = detail != null ? detail : "";
        board.auditLog.add(e);
    }

    public static void autoLayout(BoardModels.Board board, boolean kanbanMode) {
        if (board == null) return;
        Map<String, List<BoardModels.BoardNode>> cols = new LinkedHashMap<>();
        String[] order = kanbanMode
                ? new String[]{"locked", "planned", "in_progress", "needs_redo", "done"}
                : new String[]{"character", "sprite_sheet", "location", "scene", "milestone", "task", "note"};
        for (String key : order) cols.put(key, new ArrayList<>());
        for (BoardModels.BoardNode n : board.nodes) {
            String key = kanbanMode ? n.status : n.type;
            if (!cols.containsKey(key)) cols.put(key, new ArrayList<>());
            cols.get(key).add(n);
        }
        float x = 80f;
        for (List<BoardModels.BoardNode> list : cols.values()) {
            if (list.isEmpty()) continue;
            float y = 80f;
            for (BoardModels.BoardNode n : list) {
                n.x = x;
                n.y = y;
                float h = n.h > 80 ? n.h : (n.imagePath.isEmpty() ? 160f : 245f);
                y += h + 44f;
            }
            x += 360f;
        }
        appendAudit(board, "director", "auto_layout", "", "", kanbanMode ? "Kanban" : "Pipeline");
        saveBoard(board);
    }

    public static int flagAllByAi(BoardModels.Board board, String aiAuthor, String reason) {
        if (board == null || aiAuthor == null) return 0;
        int count = 0;
        String target = AiBrandKit.canonicalKey(aiAuthor);
        String now = nowIso();
        for (BoardModels.BoardNode n : board.nodes) {
            if ("locked".equals(n.status)) continue;
            if (target.equals(AiBrandKit.canonicalKey(n.lastEditedBy))) {
                n.failedAi = n.lastEditedBy;
                n.status = "needs_redo";
                n.redoReason = reason != null ? reason.trim() : "Redo required";
                n.updatedAt = now;
                appendAudit(board, "director", "flag_redo", n.id, n.title, "failed_ai=" + n.failedAi + "; " + n.redoReason);
                count++;
            }
        }
        if (count > 0) {
            saveBoard(board);
            postMeetingMessage(board.projectId, "director", "critique",
                    "Flagged " + count + " card(s) by " + aiAuthor + " in " + board.id + " for REDO: " + reason);
        }
        return count;
    }

    public static String buildHandoffPrompt(BoardModels.Board board) {
        if (board == null) return "";
        BoardModels.StudioPreferences prefs = loadPreferences();
        List<BoardModels.MemoryItem> mem = loadMemory(board.projectId);
        StringBuilder sb = new StringBuilder();
        sb.append("STORYSTUDIO UNIFIED MEMORY & HANDOFF\n");
        sb.append("Project: ").append(board.projectId).append("  |  Episode: ").append(board.id).append("\n");
        sb.append("FIRST CALL MCP: studio_whats_going_on()\n\n");

        sb.append("DIRECTOR PREFERENCES:\n");
        for (Map.Entry<String, String> e : prefs.tasteProfile.entrySet()) {
            sb.append("- ").append(e.getKey()).append(": ").append(e.getValue()).append("\n");
        }
        for (String r : prefs.customRules) sb.append("- ").append(r).append("\n");

        sb.append("\nPROJECT MEMORY (").append(mem.size()).append(" items):\n");
        for (BoardModels.MemoryItem m : mem) {
            sb.append("- [").append(m.key).append("] ").append(m.value).append("\n");
        }

        sb.append("\nFLAGGED FOR REDO (FIX FIRST):\n");
        int rc = 0;
        for (BoardModels.BoardNode n : board.nodes) {
            if ("needs_redo".equals(n.status)) {
                rc++;
                sb.append("- ").append(n.title).append(" (failed AI: ")
                  .append(n.failedAi.isEmpty() ? n.lastEditedBy : n.failedAi)
                  .append(") -> ").append(n.redoReason).append("\n");
            }
        }
        if (rc == 0) sb.append("- None\n");
        return sb.toString();
    }

    public static List<String> getParticipatingAis(BoardModels.Board board) {
        List<String> out = new ArrayList<>();
        if (board == null) return out;
        for (BoardModels.BoardNode n : board.nodes) {
            for (String k : n.getUniqueContributorKeys()) {
                if (!out.contains(k)) out.add(k);
            }
        }
        Collections.sort(out);
        return out;
    }
}
