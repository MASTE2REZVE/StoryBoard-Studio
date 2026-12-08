package com.storystudio.board;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class BoardCanvasView extends View {

    public enum ToolMode { SELECT, DRAW, ERASE, STICKY, CONNECT }

    public interface Listener {
        void onBeforeMutate();
        void onNodeTapped(BoardModels.BoardNode node);
        void onNodeMoved(BoardModels.BoardNode node);
        void onToggleLinkNodes(BoardModels.BoardNode from, BoardModels.BoardNode to);
        void onDropStickyAt(float worldX, float worldY);
        void onCanvasMutated();
    }

    private BoardModels.Board board;
    private final ImageCache imageCache;
    private Listener listener;

    private float panX = 40f;
    private float panY = 84f;
    private float scale = 0.85f;

    private ToolMode toolMode = ToolMode.SELECT;
    private String penColorHex = "#C8924A";
    private BoardModels.BoardNode connectSource = null;
    private BoardModels.CanvasStroke activeStroke = null;

    private String statusFilter = "all";
    private String aiFilter = "";

    private final ScaleGestureDetector scaleDetector;
    private BoardModels.BoardNode draggingNode = null;
    private boolean nodeDragSnapshotTaken = false;
    private boolean eraseSnapshotTaken = false;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private float lastTouchX, lastTouchY;
    private float downTouchX, downTouchY;
    private float lastFocusX, lastFocusY;
    private boolean movedSignificantly = false;
    private boolean isMultiTouch = false;

    private static final int COL_BG = Color.parseColor("#0F1012");
    private static final int COL_DOT = Color.parseColor("#23262E");
    private static final int COL_CARD = Color.parseColor("#181A20");
    private static final int COL_NOTE_BG = Color.parseColor("#242018");
    private static final int COL_CARD_DIM = Color.parseColor("#121317");
    private static final int COL_BORDER = Color.parseColor("#2E333D");
    private static final int COL_LOCKED = Color.parseColor("#5E9E76");
    private static final int COL_REDO = Color.parseColor("#D15B5B");
    private static final int COL_PROGRESS = Color.parseColor("#C8924A");
    private static final int COL_DONE = Color.parseColor("#6E88A8");
    private static final int COL_TEXT = Color.parseColor("#F2EFE9");
    private static final int COL_MUTED = Color.parseColor("#9A978F");
    private static final int COL_EDGE = Color.parseColor("#5A606E");

    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint imageBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint metaPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint bodyPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint edgeLabelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint chipTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private final RectF tmpRect = new RectF();
    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();
    private final Path edgePath = new Path();
    private final Path arrowPath = new Path();
    private final Path drawPath = new Path();

    public BoardCanvasView(Context ctx, ImageCache cache) {
        super(ctx);
        this.imageCache = cache;

        dotPaint.setColor(COL_DOT);
        dotPaint.setStyle(Paint.Style.FILL);
        cardFillPaint.setStyle(Paint.Style.FILL);
        cardStrokePaint.setStyle(Paint.Style.STROKE);
        cardStrokePaint.setStrokeWidth(1.6f);
        imageBgPaint.setColor(Color.parseColor("#0A0B0D"));
        imageBgPaint.setStyle(Paint.Style.FILL);
        badgeBgPaint.setColor(Color.parseColor("#CC111318"));
        badgeBgPaint.setStyle(Paint.Style.FILL);
        edgePaint.setColor(COL_EDGE);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(2.2f);
        arrowPaint.setColor(COL_EDGE);
        arrowPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        titlePaint.setColor(COL_TEXT);
        titlePaint.setTextSize(16.5f);
        titlePaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        metaPaint.setColor(COL_MUTED);
        metaPaint.setTextSize(11.8f);
        metaPaint.setTypeface(Typeface.MONOSPACE);
        bodyPaint.setColor(COL_MUTED);
        bodyPaint.setTextSize(12.8f);
        bodyPaint.setTypeface(Typeface.SANS_SERIF);
        edgeLabelPaint.setColor(COL_MUTED);
        edgeLabelPaint.setTextSize(11.5f);
        edgeLabelPaint.setTextAlign(Paint.Align.CENTER);
        chipTextPaint.setColor(COL_TEXT);
        chipTextPaint.setTextSize(10.8f);
        chipTextPaint.setTypeface(Typeface.MONOSPACE);

        scaleDetector = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                isMultiTouch = true;
                draggingNode = null;
                activeStroke = null;
                lastFocusX = d.getFocusX();
                lastFocusY = d.getFocusY();
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float factor = d.getScaleFactor();
                if (Float.isNaN(factor) || Float.isInfinite(factor) || factor <= 0f) return true;
                float fx = d.getFocusX();
                float fy = d.getFocusY();

                panX += (fx - lastFocusX);
                panY += (fy - lastFocusY);

                float newScale = Math.max(0.20f, Math.min(3.0f, scale * factor));
                float worldX = (fx - panX) / scale;
                float worldY = (fy - panY) / scale;
                scale = newScale;
                panX = fx - worldX * scale;
                panY = fy - worldY * scale;

                lastFocusX = fx;
                lastFocusY = fy;
                invalidate();
                return true;
            }
        });
        scaleDetector.setQuickScaleEnabled(false);
    }

    public void setListener(Listener l) { this.listener = l; }

    public void setBoard(BoardModels.Board b) {
        this.board = b;
        this.connectSource = null;
        this.activeStroke = null;
        invalidate();
    }

    public void setToolMode(ToolMode mode) {
        this.toolMode = mode;
        this.connectSource = null;
        this.activeStroke = null;
        invalidate();
    }

    public ToolMode getToolMode() { return toolMode; }
    public void setPenColorHex(String hex) { this.penColorHex = hex; }
    public float getCenterWorldX() { return (getWidth() * 0.5f - panX) / scale; }
    public float getCenterWorldY() { return (getHeight() * 0.5f - panY) / scale; }
    public String getAiFilter() { return aiFilter; }

    public void setFilter(String status, String ai) {
        this.statusFilter = status != null ? status : "all";
        this.aiFilter = ai != null ? ai : "";
        invalidate();
    }

    public void fitToScreen() {
        if (board == null || board.nodes.isEmpty() || getWidth() == 0 || getHeight() == 0) {
            panX = 80f; panY = 84f; scale = 0.85f;
            invalidate();
            return;
        }
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (BoardModels.BoardNode n : board.nodes) {
            minX = Math.min(minX, n.x); minY = Math.min(minY, n.y);
            maxX = Math.max(maxX, n.x + n.w); maxY = Math.max(maxY, n.y + n.h);
        }
        float pad = 90f;
        float contentW = Math.max(200f, (maxX - minX) + pad * 2);
        float contentH = Math.max(200f, (maxY - minY) + pad * 2);
        float sx = (getWidth() - 70f) / contentW;
        float sy = (getHeight() - 56f) / contentH;
        scale = Math.max(0.30f, Math.min(1.25f, Math.min(sx, sy)));
        panX = 40f + (getWidth() - 40f - (maxX - minX) * scale) * 0.5f - minX * scale;
        panY = 42f + (getHeight() - 42f - (maxY - minY) * scale) * 0.5f - minY * scale;
        invalidate();
    }

    private boolean matchesFilter(BoardModels.BoardNode n) {
        boolean statusOk = "all".equals(statusFilter) || statusFilter.equalsIgnoreCase(n.status);
        boolean aiOk = true;
        if (!aiFilter.isEmpty()) {
            String target = AiBrandKit.canonicalKey(aiFilter);
            aiOk = n.getUniqueContributorKeys().contains(target);
        }
        return statusOk && aiOk;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(COL_BG);

        float step = 36f * scale;
        if (step >= 12f) {
            float startX = ((panX % step) + step) % step;
            float startY = ((panY % step) + step) % step;
            float r = Math.max(1.1f, 1.5f * scale);
            for (float gx = startX; gx < getWidth(); gx += step) {
                for (float gy = startY; gy < getHeight(); gy += step) {
                    canvas.drawCircle(gx, gy, r, dotPaint);
                }
            }
        }

        if (board == null) return;
        canvas.save();
        canvas.translate(panX, panY);
        canvas.scale(scale, scale);

        Map<String, BoardModels.BoardNode> byId = new HashMap<>();
        for (BoardModels.BoardNode n : board.nodes) byId.put(n.id, n);

        for (BoardModels.BoardEdge e : board.edges) {
            BoardModels.BoardNode a = byId.get(e.from);
            BoardModels.BoardNode b = byId.get(e.to);
            if (a != null && b != null) drawEdge(canvas, a, b, e.label);
        }
        for (BoardModels.BoardNode n : board.nodes) drawNode(canvas, n);
        for (BoardModels.CanvasStroke s : board.strokes) drawStroke(canvas, s);
        if (activeStroke != null) drawStroke(canvas, activeStroke);

        canvas.restore();
    }

    private void drawStroke(Canvas c, BoardModels.CanvasStroke s) {
        if (s.points == null || s.points.size() < 2) return;
        try { strokePaint.setColor(Color.parseColor(s.color)); }
        catch (Exception e) { strokePaint.setColor(COL_PROGRESS); }
        strokePaint.setStrokeWidth(s.width);
        drawPath.reset();
        float[] p0 = s.points.get(0);
        drawPath.moveTo(p0[0], p0[1]);
        for (int i = 1; i < s.points.size(); i++) {
            float[] prev = s.points.get(i - 1);
            float[] cur = s.points.get(i);
            drawPath.quadTo(prev[0], prev[1], (prev[0] + cur[0]) * 0.5f, (prev[1] + cur[1]) * 0.5f);
        }
        float[] last = s.points.get(s.points.size() - 1);
        drawPath.lineTo(last[0], last[1]);
        c.drawPath(drawPath, strokePaint);
    }

    private float[] edgeEndpoints(BoardModels.BoardNode a, BoardModels.BoardNode b) {
        float ax = a.x + a.w * 0.5f, ay = a.y + a.h * 0.5f;
        float bx = b.x + b.w * 0.5f, by = b.y + b.h * 0.5f;
        float dx = bx - ax, dy = by - ay;
        if (Math.abs(dx) > Math.abs(dy)) {
            return new float[]{dx >= 0 ? a.x + a.w : a.x, ay, dx >= 0 ? b.x : b.x + b.w, by};
        }
        return new float[]{ax, dy >= 0 ? a.y + a.h : a.y, bx, dy >= 0 ? b.y : b.y + b.h};
    }

    private void drawEdge(Canvas c, BoardModels.BoardNode a, BoardModels.BoardNode b, String label) {
        float[] pts = edgeEndpoints(a, b);
        float sx = pts[0], sy = pts[1], ex = pts[2], ey = pts[3];
        float dx = Math.abs(ex - sx), dy = Math.abs(ey - sy);
        float cx1 = dx > dy ? sx + (ex - sx) * 0.45f : sx;
        float cy1 = dx > dy ? sy : sy + (ey - sy) * 0.45f;
        float cx2 = dx > dy ? ex - (ex - sx) * 0.45f : ex;
        float cy2 = dx > dy ? ey : ey - (ey - sy) * 0.45f;

        edgePath.reset();
        edgePath.moveTo(sx, sy);
        edgePath.cubicTo(cx1, cy1, cx2, cy2, ex, ey);
        c.drawPath(edgePath, edgePaint);

        double angle = Math.atan2(ey - cy2, ex - cx2);
        float len = 11f;
        arrowPath.reset();
        arrowPath.moveTo(ex, ey);
        arrowPath.lineTo((float) (ex - len * Math.cos(angle - 0.45)), (float) (ey - len * Math.sin(angle - 0.45)));
        arrowPath.lineTo((float) (ex - len * Math.cos(angle + 0.45)), (float) (ey - len * Math.sin(angle + 0.45)));
        arrowPath.close();
        c.drawPath(arrowPath, arrowPaint);

        if (label != null && !label.isEmpty()) {
            c.drawText(label, (sx + ex) * 0.5f, (sy + ey) * 0.5f - 6f, edgeLabelPaint);
        }
    }

    private void drawNode(Canvas c, BoardModels.BoardNode n) {
        boolean active = matchesFilter(n);
        boolean isConnSrc = (connectSource != null && connectSource.id.equals(n.id));
        boolean isSticky = "note".equalsIgnoreCase(n.type) && (n.imagePath == null || n.imagePath.isEmpty());
        boolean isRedo = "needs_redo".equals(n.status);
        String primaryAi = (isRedo && n.failedAi != null && !n.failedAi.isEmpty()) ? n.failedAi : n.lastEditedBy;
        AiBrandKit.Brand brand = AiBrandKit.resolve(primaryAi);

        tmpRect.set(n.x, n.y, n.x + n.w, n.y + n.h);
        cardFillPaint.setColor(!active ? COL_CARD_DIM : (isSticky ? COL_NOTE_BG : COL_CARD));
        c.drawRect(tmpRect, cardFillPaint);

        int borderCol = isSticky ? COL_PROGRESS : COL_BORDER;
        if (isConnSrc) { borderCol = COL_PROGRESS; cardStrokePaint.setStrokeWidth(3.2f); }
        else if (!aiFilter.isEmpty() && active) { borderCol = brand.accentColor; cardStrokePaint.setStrokeWidth(2.6f); }
        else if (isRedo) { borderCol = COL_REDO; cardStrokePaint.setStrokeWidth(2.4f); }
        else if ("locked".equals(n.status)) { borderCol = COL_LOCKED; cardStrokePaint.setStrokeWidth(2.0f); }
        else if ("in_progress".equals(n.status)) { borderCol = COL_PROGRESS; cardStrokePaint.setStrokeWidth(1.8f); }
        else { cardStrokePaint.setStrokeWidth(1.4f); }
        cardStrokePaint.setColor(borderCol);
        c.drawRect(tmpRect, cardStrokePaint);

        float cursorY = n.y;
        boolean hasImg = n.imagePath != null && !n.imagePath.isEmpty();
        if (hasImg) {
            float imgH = Math.min(130f, n.h * 0.52f);
            dstRect.set(n.x + 1f, n.y + 1f, n.x + n.w - 1f, n.y + imgH);
            c.drawRect(dstRect, imageBgPaint);

            File mf = BoardStore.resolveMediaFile(n.imagePath);
            if (mf != null) {
                String abs = mf.getAbsolutePath();
                Bitmap bmp = imageCache.getCached(abs, 320);
                if (bmp != null && !bmp.isRecycled()) {
                    boolean portraitBias = "sprite_sheet".equals(n.type) || "character".equals(n.type);
                    drawFramedBitmap(c, bmp, dstRect, portraitBias);
                } else {
                    imageCache.loadAsync(abs, 320, 220, (k, b) -> invalidate());
                }
            }
            cursorY = n.y + imgH;
        }

        // Top-right mini Step + AI Logo badge right inside the card!
        String stepBadge = n.resolveStepBadge();
        if (!stepBadge.isEmpty()) {
            String badgeTxt = stepBadge.length() > 14 ? stepBadge.substring(0, 14) : stepBadge;
            float tw = chipTextPaint.measureText(badgeTxt);
            float bw = tw + 28f;
            float bh = 22f;
            float bx = n.x + n.w - bw - 8f;
            float by = n.y + 8f;
            c.drawRect(bx, by, bx + bw, by + bh, badgeBgPaint);
            AiBrandKit.drawLogo(c, bx + 11f, by + bh * 0.5f, 7.5f, primaryAi, isRedo);
            chipTextPaint.setColor(active ? COL_TEXT : COL_MUTED);
            c.drawText(badgeTxt, bx + 22f, by + 14.5f, chipTextPaint);
        } else {
            // Even without a step label, show crisp mini AI logo in top-right corner
            AiBrandKit.drawLogo(c, n.x + n.w - 18f, n.y + 18f, 10.5f, primaryAi, isRedo);
        }

        float padX = 14f;
        float textW = Math.max(40f, n.w - padX * 2 - (hasImg ? 0f : 32f));

        cursorY += 19f;
        metaPaint.setColor(statusColor(n.status));
        c.drawText(TextUtils.ellipsize(formatStatus(n.status) + "  /  " + n.type, metaPaint, textW, TextUtils.TruncateAt.END).toString(),
                n.x + padX, cursorY, metaPaint);

        cursorY += 21f;
        titlePaint.setColor(active ? COL_TEXT : COL_MUTED);
        c.drawText(TextUtils.ellipsize(n.title, titlePaint, n.w - padX * 2, TextUtils.TruncateAt.END).toString(),
                n.x + padX, cursorY, titlePaint);

        String sub = (isRedo && !n.redoReason.isEmpty()) ? "REDO: " + n.redoReason : n.notes;
        if (sub != null && !sub.isEmpty() && cursorY + 18f < n.y + n.h - 32f) {
            cursorY += 18f;
            bodyPaint.setColor(isRedo ? COL_REDO : COL_MUTED);
            c.drawText(TextUtils.ellipsize(sub.replace('\n', ' '), bodyPaint, n.w - padX * 2, TextUtils.TruncateAt.END).toString(),
                    n.x + padX, cursorY, bodyPaint);
        }

        // Bottom AI Attribution Bar: Mini Logo + Agent Name + Multi-AI Contributor Stack!
        float footerCy = n.y + n.h - 15f;
        float logoR = 9.5f;
        AiBrandKit.drawLogo(c, n.x + padX + logoR, footerCy, logoR, primaryAi, isRedo);

        metaPaint.setColor(active ? brand.accentColor : COL_MUTED);
        String whoText = brand.displayName;
        int editCount = n.contributors != null ? n.contributors.size() : 0;
        if (editCount > 1) whoText += " (" + editCount + ")";
        c.drawText(TextUtils.ellipsize(whoText, metaPaint, n.w - 115f, TextUtils.TruncateAt.END).toString(),
                n.x + padX + logoR * 2f + 7f, footerCy + 4f, metaPaint);

        // Right-side overlapping mini logo stack for all AIs who touched this card
        List<String> keys = n.getUniqueContributorKeys();
        if (keys.size() > 1) {
            int maxShow = Math.min(4, keys.size());
            float stackX = n.x + n.w - padX - 8f;
            for (int i = maxShow - 1; i >= 0; i--) {
                AiBrandKit.drawLogo(c, stackX, footerCy, 8.2f, keys.get(i), false);
                stackX -= 13.5f;
            }
        }
    }

    private void drawFramedBitmap(Canvas c, Bitmap bmp, RectF dst, boolean biasTop) {
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        if (bw <= 0 || bh <= 0) return;
        float dstAspect = dst.width() / dst.height();
        float bmpAspect = (float) bw / bh;
        int sw, sh, sx, sy;
        if (bmpAspect > dstAspect) {
            sh = bh; sw = (int) (bh * dstAspect); sx = (bw - sw) / 2; sy = 0;
        } else {
            sw = bw; sh = (int) (bw / dstAspect); sx = 0;
            sy = biasTop ? Math.max(0, (bh - sh) / 8) : (bh - sh) / 2;
        }
        srcRect.set(sx, sy, sx + sw, sy + sh);
        c.drawBitmap(bmp, srcRect, dst, bmpPaint);
    }

    private static int statusColor(String status) {
        if ("locked".equals(status)) return COL_LOCKED;
        if ("needs_redo".equals(status)) return COL_REDO;
        if ("in_progress".equals(status)) return COL_PROGRESS;
        if ("done".equals(status)) return COL_DONE;
        return COL_MUTED;
    }

    private static String formatStatus(String status) {
        if (status == null) return "Planned";
        switch (status.toLowerCase(Locale.US)) {
            case "locked": return "LOCKED CANON";
            case "needs_redo": return "NEEDS REDO";
            case "in_progress": return "In Progress";
            case "done": return "Done";
            default: return "Planned";
        }
    }

    private BoardModels.BoardNode hitTest(float screenX, float screenY) {
        if (board == null) return null;
        float wx = (screenX - panX) / scale;
        float wy = (screenY - panY) / scale;
        for (int i = board.nodes.size() - 1; i >= 0; i--) {
            BoardModels.BoardNode n = board.nodes.get(i);
            if (wx >= n.x && wx <= n.x + n.w && wy >= n.y && wy <= n.y + n.h) return n;
        }
        return null;
    }

    private boolean eraseStrokesOrEdgesNear(float wx, float wy) {
        if (board == null) return false;
        float radius = 26f / scale;
        float r2 = radius * radius;
        boolean removed = false;

        for (int i = board.strokes.size() - 1; i >= 0; i--) {
            BoardModels.CanvasStroke s = board.strokes.get(i);
            for (float[] pt : s.points) {
                float dx = pt[0] - wx, dy = pt[1] - wy;
                if (dx * dx + dy * dy <= r2) {
                    if (!eraseSnapshotTaken && listener != null) { listener.onBeforeMutate(); eraseSnapshotTaken = true; }
                    board.strokes.remove(i);
                    removed = true;
                    break;
                }
            }
        }

        if (!board.edges.isEmpty()) {
            Map<String, BoardModels.BoardNode> byId = new HashMap<>();
            for (BoardModels.BoardNode n : board.nodes) byId.put(n.id, n);
            for (int i = board.edges.size() - 1; i >= 0; i--) {
                BoardModels.BoardEdge e = board.edges.get(i);
                BoardModels.BoardNode a = byId.get(e.from);
                BoardModels.BoardNode b = byId.get(e.to);
                if (a == null || b == null) continue;
                float[] pts = edgeEndpoints(a, b);
                if (distToSegmentSq(wx, wy, pts[0], pts[1], pts[2], pts[3]) <= r2) {
                    if (!eraseSnapshotTaken && listener != null) { listener.onBeforeMutate(); eraseSnapshotTaken = true; }
                    board.edges.remove(i);
                    removed = true;
                }
            }
        }
        return removed;
    }

    private static float distToSegmentSq(float px, float py, float x1, float y1, float x2, float y2) {
        float vx = x2 - x1, vy = y2 - y1;
        float len2 = vx * vx + vy * vy;
        if (len2 <= 0.001f) return (px - x1) * (px - x1) + (py - y1) * (py - y1);
        float t = Math.max(0f, Math.min(1f, ((px - x1) * vx + (py - y1) * vy) / len2));
        float cx = x1 + t * vx, cy = y1 + t * vy;
        return (px - cx) * (px - cx) + (py - cy) * (py - cy);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        scaleDetector.onTouchEvent(ev);

        int action = ev.getActionMasked();

        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            isMultiTouch = true;
            draggingNode = null;
            activeStroke = null;
            return true;
        }

        if (action == MotionEvent.ACTION_POINTER_UP) {
            int liftedIndex = ev.getActionIndex();
            int liftedId = ev.getPointerId(liftedIndex);
            if (liftedId == activePointerId) {
                int newIdx = liftedIndex == 0 ? 1 : 0;
                if (newIdx < ev.getPointerCount()) {
                    activePointerId = ev.getPointerId(newIdx);
                    lastTouchX = ev.getX(newIdx);
                    lastTouchY = ev.getY(newIdx);
                }
            }
            return true;
        }

        if (ev.getPointerCount() > 1 || scaleDetector.isInProgress()) {
            return true;
        }

        if (isMultiTouch) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                isMultiTouch = false;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
            }
            return true;
        }

        int ptrIdx = (activePointerId != MotionEvent.INVALID_POINTER_ID)
                ? ev.findPointerIndex(activePointerId) : 0;
        if (ptrIdx < 0) ptrIdx = 0;
        float x = ev.getX(ptrIdx), y = ev.getY(ptrIdx);
        float wx = (x - panX) / scale, wy = (y - panY) / scale;

        if (toolMode == ToolMode.DRAW) {
            if (action == MotionEvent.ACTION_DOWN) {
                activePointerId = ev.getPointerId(0);
                activeStroke = new BoardModels.CanvasStroke();
                activeStroke.id = "st_" + UUID.randomUUID().toString().substring(0, 8);
                activeStroke.color = penColorHex;
                activeStroke.width = 4.0f / Math.max(0.5f, Math.min(1.5f, scale));
                activeStroke.points.add(new float[]{wx, wy});
                invalidate();
                return true;
            } else if (action == MotionEvent.ACTION_MOVE && activeStroke != null) {
                float[] last = activeStroke.points.get(activeStroke.points.size() - 1);
                if (Math.hypot(wx - last[0], wy - last[1]) >= 4f) {
                    activeStroke.points.add(new float[]{wx, wy});
                    invalidate();
                }
                return true;
            } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && activeStroke != null) {
                if (board != null && activeStroke.points.size() >= 2) {
                    if (listener != null) listener.onBeforeMutate();
                    board.strokes.add(activeStroke);
                    if (listener != null) listener.onCanvasMutated();
                }
                activeStroke = null;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                invalidate();
                return true;
            }
        }

        if (toolMode == ToolMode.ERASE) {
            if (action == MotionEvent.ACTION_DOWN) {
                activePointerId = ev.getPointerId(0);
                eraseSnapshotTaken = false;
            }
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                if (eraseStrokesOrEdgesNear(wx, wy)) invalidate();
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (eraseSnapshotTaken && listener != null) listener.onCanvasMutated();
                eraseSnapshotTaken = false;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                return true;
            }
        }

        if (toolMode == ToolMode.STICKY) {
            if (action == MotionEvent.ACTION_DOWN) {
                activePointerId = ev.getPointerId(0);
                downTouchX = x; downTouchY = y;
                return true;
            }
            if (action == MotionEvent.ACTION_UP) {
                if (Math.hypot(x - downTouchX, y - downTouchY) < 20f && listener != null) {
                    listener.onDropStickyAt(wx, wy);
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                return true;
            }
            return true;
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = ev.getPointerId(0);
                downTouchX = x; downTouchY = y;
                lastTouchX = x; lastTouchY = y;
                movedSignificantly = false;
                nodeDragSnapshotTaken = false;
                draggingNode = (toolMode == ToolMode.SELECT) ? hitTest(x, y) : null;
                return true;

            case MotionEvent.ACTION_MOVE:
                float dx = x - lastTouchX, dy = y - lastTouchY;
                if (Math.hypot(x - downTouchX, y - downTouchY) > 12f) movedSignificantly = true;
                if (draggingNode != null && toolMode == ToolMode.SELECT) {
                    if (!nodeDragSnapshotTaken && movedSignificantly && listener != null) {
                        listener.onBeforeMutate();
                        nodeDragSnapshotTaken = true;
                    }
                    draggingNode.x += dx / scale;
                    draggingNode.y += dy / scale;
                } else {
                    panX += dx; panY += dy;
                }
                lastTouchX = x; lastTouchY = y;
                invalidate();
                return true;

            case MotionEvent.ACTION_UP:
                if (!movedSignificantly) {
                    BoardModels.BoardNode hit = hitTest(x, y);
                    if (hit != null) {
                        if (toolMode == ToolMode.CONNECT) {
                            if (connectSource == null) { connectSource = hit; invalidate(); }
                            else if (!connectSource.id.equals(hit.id)) {
                                if (listener != null) listener.onToggleLinkNodes(connectSource, hit);
                                connectSource = null;
                                invalidate();
                            }
                        } else if (listener != null) {
                            listener.onNodeTapped(hit);
                        }
                    } else if (toolMode == ToolMode.CONNECT) {
                        connectSource = null;
                        invalidate();
                    }
                } else if (draggingNode != null && toolMode == ToolMode.SELECT) {
                    draggingNode.x = Math.round(draggingNode.x / 10f) * 10f;
                    draggingNode.y = Math.round(draggingNode.y / 10f) * 10f;
                    if (listener != null) listener.onNodeMoved(draggingNode);
                    invalidate();
                }
                draggingNode = null;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                return true;

            case MotionEvent.ACTION_CANCEL:
                draggingNode = null;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                return true;
        }
        return super.onTouchEvent(ev);
    }
}
