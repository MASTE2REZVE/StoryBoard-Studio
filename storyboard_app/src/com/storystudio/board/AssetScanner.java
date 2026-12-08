package com.storystudio.board;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class AssetScanner {

    private static final Set<String> SKIP_DIRS = new HashSet<>(Arrays.asList(
            ".git", ".opencode", "__pycache__", "archive", "99_Engine_And_Archive",
            "mcp_bridge", "storyboard_app", "tts_local", "sfx_library",
            "sfx_library_cosmic", "boards", "workspaces", "books", "youtube", "docs"
    ));

    public static List<BoardModels.AssetItem> scanProject(BoardModels.ProjectInfo project, int maxItems) {
        List<BoardModels.AssetItem> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        File studioRoot = new File(BoardStore.STUDIO_ROOT);
        if (!studioRoot.exists()) return out;

        List<File> scanRoots = new ArrayList<>();
        if (project != null && project.assetRoots != null && !project.assetRoots.isEmpty()) {
            for (String rel : project.assetRoots) {
                File cand = new File(studioRoot, rel);
                if (cand.exists() && cand.isDirectory()) scanRoots.add(cand);
            }
        }
        if (scanRoots.isEmpty()) scanRoots.add(studioRoot);

        String rootPath = studioRoot.getAbsolutePath();
        for (File r : scanRoots) {
            walk(r, rootPath, seen, out, maxItems);
            if (out.size() >= maxItems) break;
        }
        return out;
    }

    private static void walk(File dir, String rootPath, Set<String> seen, List<BoardModels.AssetItem> out, int maxItems) {
        if (out.size() >= maxItems) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        Arrays.sort(children, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : children) {
            if (out.size() >= maxItems) return;
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (!SKIP_DIRS.contains(name)) walk(f, rootPath, seen, out, maxItems);
            } else {
                String low = name.toLowerCase(Locale.US);
                if (low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".webp")) {
                    String abs = f.getAbsolutePath();
                    String rel = abs.startsWith(rootPath + "/") ? abs.substring(rootPath.length() + 1) : name;
                    if (seen.add(rel)) {
                        out.add(new BoardModels.AssetItem(name, rel, abs, classify(rel), f.length()));
                    }
                }
            }
        }
    }

    public static String classify(String relPath) {
        String low = relPath.toLowerCase(Locale.US);
        if (low.contains("sprite") || low.contains("char")) return "character_sprite";
        if (low.contains("master_ref") || low.contains("ref")) return "master_ref";
        if (low.contains("background") || low.contains("bg") || low.contains("room")
                || low.contains("apartment") || low.contains("home") || low.contains("hall")
                || low.contains("street") || low.contains("para_") || low.contains("plate")) {
            return "location_background";
        }
        if (low.contains("episode") || low.contains("short") || low.contains("contact") || low.contains("thumb")) {
            return "episode_frame";
        }
        return "other";
    }
}
