package com.storystudio.board;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class BoardModels {

    public static final String[] NODE_TYPES = {
        "scene", "character", "location", "sprite_sheet", "note", "milestone", "task"
    };

    public static final String[] NODE_STATUSES = {
        "planned", "in_progress", "done", "locked", "needs_redo"
    };

    public static class ProjectInfo {
        public String id = "";
        public String title = "";
        public String channel = "";
        public String voice = "";
        public String artStyle = "";
        public String coverImage = "";
        public List<String> assetRoots = new ArrayList<>();
        public List<String> episodeIds = new ArrayList<>();

        public static ProjectInfo fromJson(JSONObject o, String fallbackId) {
            ProjectInfo p = new ProjectInfo();
            p.id = o.optString("id", fallbackId);
            p.title = o.optString("title", p.id);
            p.channel = o.optString("channel", "");
            p.voice = o.optString("voice", "");
            p.artStyle = o.optString("art_style", "");
            p.coverImage = o.optString("cover_image", "");
            JSONArray ar = o.optJSONArray("asset_roots");
            if (ar != null) {
                for (int i = 0; i < ar.length(); i++) {
                    String r = ar.optString(i, "");
                    if (!r.isEmpty()) p.assetRoots.add(r);
                }
            }
            return p;
        }
    }

    public static class MemoryItem {
        public String id = "";
        public String category = "rule";
        public String key = "";
        public String value = "";
        public boolean locked = false;
        public String author = "director";
        public String updatedAt = "";

        public static MemoryItem fromJson(JSONObject o) {
            MemoryItem m = new MemoryItem();
            m.id = o.optString("id", "");
            m.category = o.optString("category", "rule");
            m.key = o.optString("key", "");
            m.value = o.optString("value", "");
            m.locked = o.optBoolean("locked", false);
            m.author = o.optString("author", "director");
            m.updatedAt = o.optString("updated_at", "");
            return m;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("category", category);
            o.put("key", key);
            o.put("value", value);
            o.put("locked", locked);
            o.put("author", author);
            o.put("updated_at", updatedAt);
            return o;
        }
    }

    public static class MeetingMessage {
        public String id = "";
        public String timestamp = "";
        public String aiAuthor = "director";
        public String kind = "handoff";
        public String message = "";

        public static MeetingMessage fromJson(JSONObject o) {
            MeetingMessage m = new MeetingMessage();
            m.id = o.optString("id", "");
            m.timestamp = o.optString("timestamp", "");
            m.aiAuthor = o.optString("ai_author", "director");
            m.kind = o.optString("kind", "handoff");
            m.message = o.optString("message", "");
            return m;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("timestamp", timestamp);
            o.put("ai_author", aiAuthor);
            o.put("kind", kind);
            o.put("message", message);
            o.put("related_node_ids", new JSONArray());
            return o;
        }
    }

    public static class TastePhase {
        public int phase = 1;
        public String verdict = "disliked";
        public String directorNote = "";
        public String imagePath = "";
        public String aiAuthor = "director";
        public String timestamp = "";

        public static TastePhase fromJson(JSONObject o) {
            TastePhase p = new TastePhase();
            p.phase = o.optInt("phase", 1);
            p.verdict = o.optString("verdict", "disliked");
            p.directorNote = o.optString("director_note", "");
            p.imagePath = o.optString("image_path", "");
            p.aiAuthor = o.optString("ai_author", "director");
            p.timestamp = o.optString("timestamp", "");
            return p;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("phase", phase);
            o.put("verdict", verdict);
            o.put("director_note", directorNote);
            o.put("image_path", imagePath);
            o.put("ai_author", aiAuthor);
            o.put("timestamp", timestamp);
            return o;
        }
    }

    public static class TasteCase {
        public String id = "";
        public String topic = "";
        public String projectId = "";
        public String videoTimestamp = "";
        public String status = "iterating";
        public String ruleLearned = "";
        public String updatedAt = "";
        public List<TastePhase> phases = new ArrayList<>();

        public static TasteCase fromJson(JSONObject o) {
            TasteCase c = new TasteCase();
            c.id = o.optString("id", "");
            c.topic = o.optString("topic", "Visual Note");
            c.projectId = o.optString("project_id", "");
            c.videoTimestamp = o.optString("video_timestamp", "");
            c.status = o.optString("status", "iterating");
            c.ruleLearned = o.optString("rule_learned", "");
            c.updatedAt = o.optString("updated_at", "");
            JSONArray pa = o.optJSONArray("phases");
            if (pa != null) {
                for (int i = 0; i < pa.length(); i++) {
                    JSONObject po = pa.optJSONObject(i);
                    if (po != null) c.phases.add(TastePhase.fromJson(po));
                }
            }
            return c;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("topic", topic);
            o.put("project_id", projectId);
            o.put("video_timestamp", videoTimestamp);
            o.put("status", status);
            o.put("rule_learned", ruleLearned);
            o.put("updated_at", updatedAt);
            JSONArray pa = new JSONArray();
            for (TastePhase p : phases) pa.put(p.toJson());
            o.put("phases", pa);
            return o;
        }
    }

    public static class StudioPreferences {
        public String director = "Studio Director";
        public String updatedAt = "";
        public Map<String, String> tasteProfile = new LinkedHashMap<>();
        public List<String> customRules = new ArrayList<>();
        public List<TasteCase> tasteCases = new ArrayList<>();

        public static StudioPreferences fromJson(JSONObject o) {
            StudioPreferences p = new StudioPreferences();
            p.director = o.optString("director", "Studio Director");
            p.updatedAt = o.optString("updated_at", "");
            JSONObject tp = o.optJSONObject("taste_profile");
            if (tp != null) {
                Iterator<String> it = tp.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    p.tasteProfile.put(k, tp.optString(k, ""));
                }
            }
            JSONArray cr = o.optJSONArray("custom_rules");
            if (cr != null) {
                for (int i = 0; i < cr.length(); i++) {
                    String r = cr.optString(i, "");
                    if (!r.isEmpty()) p.customRules.add(r);
                }
            }
            JSONArray tc = o.optJSONArray("taste_cases");
            if (tc != null) {
                for (int i = 0; i < tc.length(); i++) {
                    JSONObject co = tc.optJSONObject(i);
                    if (co != null) p.tasteCases.add(TasteCase.fromJson(co));
                }
            }
            return p;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("director", director);
            o.put("updated_at", updatedAt);
            JSONObject tp = new JSONObject();
            for (Map.Entry<String, String> e : tasteProfile.entrySet()) {
                tp.put(e.getKey(), e.getValue());
            }
            o.put("taste_profile", tp);
            JSONArray cr = new JSONArray();
            for (String r : customRules) cr.put(r);
            o.put("custom_rules", cr);
            JSONArray tc = new JSONArray();
            for (TasteCase c : tasteCases) tc.put(c.toJson());
            o.put("taste_cases", tc);
            return o;
        }
    }

    public static class CanvasStroke {
        public String id = "";
        public String color = "#C8924A";
        public float width = 3.5f;
        public List<float[]> points = new ArrayList<>();

        public static CanvasStroke fromJson(JSONObject o) {
            CanvasStroke s = new CanvasStroke();
            s.id = o.optString("id", "");
            s.color = o.optString("color", "#C8924A");
            s.width = (float) o.optDouble("width", 3.5);
            JSONArray pa = o.optJSONArray("points");
            if (pa != null) {
                for (int i = 0; i < pa.length(); i++) {
                    JSONArray pt = pa.optJSONArray(i);
                    if (pt != null && pt.length() >= 2) {
                        s.points.add(new float[]{(float) pt.optDouble(0), (float) pt.optDouble(1)});
                    }
                }
            }
            return s;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("color", color);
            o.put("width", width);
            JSONArray pa = new JSONArray();
            for (float[] pt : points) {
                JSONArray pair = new JSONArray();
                pair.put(Math.round(pt[0] * 10.0) / 10.0);
                pair.put(Math.round(pt[1] * 10.0) / 10.0);
                pa.put(pair);
            }
            o.put("points", pa);
            return o;
        }
    }

    public static class ContributorEntry {
        public String ai = "";
        public String step = "";
        public String action = "";
        public String at = "";

        public static ContributorEntry fromJson(JSONObject o) {
            ContributorEntry c = new ContributorEntry();
            c.ai = o.optString("ai", "");
            c.step = o.optString("step", "");
            c.action = o.optString("action", "");
            c.at = o.optString("at", "");
            return c;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("ai", ai);
            o.put("step", step);
            o.put("action", action);
            o.put("at", at);
            return o;
        }
    }

    public static class Board {
        public String id = "";
        public String projectId = "";
        public String title = "";
        public String createdAt = "";
        public String updatedAt = "";
        public int revision = 1;
        public List<BoardNode> nodes = new ArrayList<>();
        public List<BoardEdge> edges = new ArrayList<>();
        public List<CanvasStroke> strokes = new ArrayList<>();
        public List<AuditEntry> auditLog = new ArrayList<>();

        public static Board fromJson(JSONObject o) {
            Board b = new Board();
            b.id = o.optString("id", "episode_1");
            b.projectId = o.optString("project_id", "");
            b.title = o.optString("title", b.id);
            b.createdAt = o.optString("created_at", "");
            b.updatedAt = o.optString("updated_at", "");
            b.revision = o.optInt("revision", 1);

            JSONArray na = o.optJSONArray("nodes");
            if (na != null) {
                for (int i = 0; i < na.length(); i++) {
                    JSONObject no = na.optJSONObject(i);
                    if (no != null) b.nodes.add(BoardNode.fromJson(no));
                }
            }
            JSONArray ea = o.optJSONArray("edges");
            if (ea != null) {
                for (int i = 0; i < ea.length(); i++) {
                    JSONObject eo = ea.optJSONObject(i);
                    if (eo != null) b.edges.add(BoardEdge.fromJson(eo));
                }
            }
            JSONArray sa = o.optJSONArray("strokes");
            if (sa != null) {
                for (int i = 0; i < sa.length(); i++) {
                    JSONObject so = sa.optJSONObject(i);
                    if (so != null) b.strokes.add(CanvasStroke.fromJson(so));
                }
            }
            JSONArray aa = o.optJSONArray("audit_log");
            if (aa != null) {
                for (int i = 0; i < aa.length(); i++) {
                    JSONObject ao = aa.optJSONObject(i);
                    if (ao != null) b.auditLog.add(AuditEntry.fromJson(ao));
                }
            }
            return b;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("project_id", projectId);
            o.put("title", title);
            o.put("created_at", createdAt);
            o.put("updated_at", updatedAt);
            o.put("revision", revision);

            JSONArray na = new JSONArray();
            for (BoardNode n : nodes) na.put(n.toJson());
            o.put("nodes", na);

            JSONArray ea = new JSONArray();
            for (BoardEdge e : edges) ea.put(e.toJson());
            o.put("edges", ea);

            JSONArray sa = new JSONArray();
            for (CanvasStroke s : strokes) sa.put(s.toJson());
            o.put("strokes", sa);

            JSONArray aa = new JSONArray();
            for (AuditEntry a : auditLog) aa.put(a.toJson());
            o.put("audit_log", aa);
            return o;
        }
    }

    public static class BoardNode {
        public String id = "";
        public String type = "scene";
        public String title = "";
        public String notes = "";
        public String imagePath = "";
        public String status = "planned";
        public float x = 80f;
        public float y = 80f;
        public float w = 300f;
        public float h = 180f;
        public String createdBy = "director";
        public String lastEditedBy = "director";
        public String stepLabel = "";
        public List<ContributorEntry> contributors = new ArrayList<>();
        public String updatedAt = "";
        public String redoReason = "";
        public String failedAi = "";
        public List<String> tags = new ArrayList<>();

        public List<String> getUniqueContributorKeys() {
            List<String> keys = new ArrayList<>();
            for (ContributorEntry c : contributors) {
                if (c.ai != null && !c.ai.trim().isEmpty()) {
                    String k = AiBrandKit.canonicalKey(c.ai);
                    if (!keys.contains(k)) keys.add(k);
                }
            }
            if (createdBy != null && !createdBy.trim().isEmpty()) {
                String k = AiBrandKit.canonicalKey(createdBy);
                if (!keys.contains(k)) keys.add(k);
            }
            if (lastEditedBy != null && !lastEditedBy.trim().isEmpty()) {
                String k = AiBrandKit.canonicalKey(lastEditedBy);
                if (!keys.contains(k)) keys.add(k);
            }
            return keys;
        }

        public String resolveStepBadge() {
            if (stepLabel != null && !stepLabel.trim().isEmpty()) return stepLabel.trim();
            if (title != null && title.matches("^\\d{1,2}\\..*")) {
                int dot = title.indexOf('.');
                return "Step " + title.substring(0, dot).trim();
            }
            return "";
        }

        public static BoardNode fromJson(JSONObject o) {
            BoardNode n = new BoardNode();
            n.id = o.optString("id", "");
            n.type = o.optString("type", "scene");
            n.title = o.optString("title", "Untitled");
            n.notes = o.optString("notes", "");
            n.imagePath = o.optString("image_path", "");
            n.status = o.optString("status", "planned");
            n.x = (float) o.optDouble("x", 80.0);
            n.y = (float) o.optDouble("y", 80.0);
            n.w = (float) o.optDouble("w", 300.0);
            n.h = (float) o.optDouble("h", n.imagePath.isEmpty() ? 160.0 : 245.0);
            n.createdBy = o.optString("created_by", "unknown");
            n.lastEditedBy = o.optString("last_edited_by", n.createdBy);
            n.stepLabel = o.optString("step_label", "");
            JSONArray ca = o.optJSONArray("contributors");
            if (ca != null) {
                for (int i = 0; i < ca.length(); i++) {
                    JSONObject co = ca.optJSONObject(i);
                    if (co != null) n.contributors.add(ContributorEntry.fromJson(co));
                }
            }
            n.updatedAt = o.optString("updated_at", "");
            n.redoReason = o.optString("redo_reason", "");
            n.failedAi = o.optString("failed_ai", "");
            JSONArray ta = o.optJSONArray("tags");
            if (ta != null) {
                for (int i = 0; i < ta.length(); i++) {
                    String t = ta.optString(i, "");
                    if (!t.isEmpty()) n.tags.add(t);
                }
            }
            return n;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("type", type);
            o.put("title", title);
            o.put("notes", notes);
            o.put("image_path", imagePath);
            o.put("status", status);
            o.put("x", x);
            o.put("y", y);
            o.put("w", w);
            o.put("h", h);
            o.put("created_by", createdBy);
            o.put("last_edited_by", lastEditedBy);
            o.put("step_label", stepLabel);
            JSONArray ca = new JSONArray();
            for (ContributorEntry c : contributors) ca.put(c.toJson());
            o.put("contributors", ca);
            o.put("updated_at", updatedAt);
            o.put("redo_reason", redoReason);
            o.put("failed_ai", failedAi);
            JSONArray ta = new JSONArray();
            for (String t : tags) ta.put(t);
            o.put("tags", ta);
            return o;
        }
    }

    public static class BoardEdge {
        public String id = "";
        public String from = "";
        public String to = "";
        public String label = "";
        public String kind = "flow";

        public static BoardEdge fromJson(JSONObject o) {
            BoardEdge e = new BoardEdge();
            e.id = o.optString("id", "");
            e.from = o.optString("from", "");
            e.to = o.optString("to", "");
            e.label = o.optString("label", "");
            e.kind = o.optString("kind", "flow");
            return e;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("from", from);
            o.put("to", to);
            o.put("label", label);
            o.put("kind", kind);
            return o;
        }
    }

    public static class AuditEntry {
        public String id = "";
        public String timestamp = "";
        public String aiAuthor = "";
        public String action = "";
        public String nodeId = "";
        public String nodeTitle = "";
        public String detail = "";

        public static AuditEntry fromJson(JSONObject o) {
            AuditEntry a = new AuditEntry();
            a.id = o.optString("id", "");
            a.timestamp = o.optString("timestamp", "");
            a.aiAuthor = o.optString("ai_author", "unknown");
            a.action = o.optString("action", "");
            a.nodeId = o.optString("node_id", "");
            a.nodeTitle = o.optString("node_title", "");
            a.detail = o.optString("detail", "");
            return a;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("timestamp", timestamp);
            o.put("ai_author", aiAuthor);
            o.put("action", action);
            o.put("node_id", nodeId);
            o.put("node_title", nodeTitle);
            o.put("detail", detail);
            return o;
        }
    }

    public static class AssetItem {
        public String name;
        public String relPath;
        public String absPath;
        public String category;
        public long sizeBytes;

        public AssetItem(String name, String relPath, String absPath, String category, long sizeBytes) {
            this.name = name;
            this.relPath = relPath;
            this.absPath = absPath;
            this.category = category;
            this.sizeBytes = sizeBytes;
        }
    }
}
