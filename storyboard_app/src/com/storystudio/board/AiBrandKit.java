package com.storystudio.board;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;

import java.util.Locale;

/**
 * Crisp native vector logos & brand identities for every AI agent / CLI.
 * Zero external bitmaps, zero AI-slop gradients — pure studio geometry.
 */
public class AiBrandKit {

    public static class Brand {
        public final String key;
        public final String displayName;
        public final int accentColor;
        public final int bgTint;

        public Brand(String key, String displayName, int accentColor, int bgTint) {
            this.key = key;
            this.displayName = displayName;
            this.accentColor = accentColor;
            this.bgTint = bgTint;
        }
    }

    private static final Brand GEMINI = new Brand("gemini", "Gemini", Color.parseColor("#6EA8FE"), Color.parseColor("#162238"));
    private static final Brand ANTIGRAVITY = new Brand("antigravity", "Anti-Gravity", Color.parseColor("#A78BFA"), Color.parseColor("#211A38"));
    private static final Brand HERMES = new Brand("hermes", "Hermes", Color.parseColor("#EAB308"), Color.parseColor("#2E2610"));
    private static final Brand DEEPSEEK = new Brand("deepseek", "DeepSeek", Color.parseColor("#3B82F6"), Color.parseColor("#13223D"));
    private static final Brand OPENCODE = new Brand("opencode", "OpenCode", Color.parseColor("#2DD4BF"), Color.parseColor("#112B29"));
    private static final Brand COMMANDCODE = new Brand("commandcode", "CommandCode", Color.parseColor("#F59E0B"), Color.parseColor("#2E210F"));
    private static final Brand CLAUDE = new Brand("claude", "Claude", Color.parseColor("#E07A5F"), Color.parseColor("#301D18"));
    private static final Brand CHATGPT = new Brand("chatgpt", "ChatGPT", Color.parseColor("#10B981"), Color.parseColor("#112B23"));
    private static final Brand QWEN = new Brand("qwen", "Qwen", Color.parseColor("#C084FC"), Color.parseColor("#261936"));
    private static final Brand DIRECTOR = new Brand("director", "Director", Color.parseColor("#C8924A"), Color.parseColor("#2B2216"));
    private static final Brand UNKNOWN = new Brand("ai", "AI Agent", Color.parseColor("#9A978F"), Color.parseColor("#20232B"));

    public static String canonicalKey(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "ai";
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.contains("dir") || s.equals("you") || s.equals("human")) return "director";
        if (s.contains("antigrav") || s.equals("agy") || s.startsWith("agy-")) return "antigravity";
        if (s.contains("hermes")) return "hermes";
        if (s.contains("deep") || s.contains("whale") || s.equals("codew")) return "deepseek";
        if (s.contains("commandcode") || s.contains("command-code") || s.equals("cmdc")) return "commandcode";
        if (s.contains("opencode")) return "opencode";
        if (s.contains("gemini") || s.contains("hydrogen") || s.contains("neon")) return "gemini";
        if (s.contains("claude") || s.contains("anthropic")) return "claude";
        if (s.contains("gpt") || s.contains("chat") || s.contains("openai") || s.contains("codex")) return "chatgpt";
        if (s.contains("qwen")) return "qwen";
        return s;
    }

    public static Brand resolve(String raw) {
        String key = canonicalKey(raw);
        switch (key) {
            case "gemini": return GEMINI;
            case "antigravity": return ANTIGRAVITY;
            case "hermes": return HERMES;
            case "deepseek": return DEEPSEEK;
            case "opencode": return OPENCODE;
            case "commandcode": return COMMANDCODE;
            case "claude": return CLAUDE;
            case "chatgpt": return CHATGPT;
            case "qwen": return QWEN;
            case "director": return DIRECTOR;
            default:
                if (raw != null && !raw.trim().isEmpty()) {
                    return new Brand(key, raw.trim(), UNKNOWN.accentColor, UNKNOWN.bgTint);
                }
                return UNKNOWN;
        }
    }

    public static void drawLogo(Canvas c, float cx, float cy, float r, String aiName, boolean redoRing) {
        Brand b = resolve(aiName);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(b.bgTint);
        c.drawCircle(cx, cy, r, fill);

        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1.4f, r * (redoRing ? 0.16f : 0.11f)));
        stroke.setColor(redoRing ? Color.parseColor("#D15B5B") : b.accentColor);
        c.drawCircle(cx, cy, r - stroke.getStrokeWidth() * 0.5f, stroke);

        Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
        glyph.setColor(b.accentColor);
        glyph.setStyle(Paint.Style.FILL);
        glyph.setStrokeCap(Paint.Cap.ROUND);
        glyph.setStrokeJoin(Paint.Join.ROUND);

        float g = r * 0.56f;
        Path p = new Path();

        switch (b.key) {
            case "gemini": {
                // 4-point curved sparkle star
                p.moveTo(cx, cy - g);
                p.quadTo(cx + g * 0.14f, cy - g * 0.14f, cx + g, cy);
                p.quadTo(cx + g * 0.14f, cy + g * 0.14f, cx, cy + g);
                p.quadTo(cx - g * 0.14f, cy + g * 0.14f, cx - g, cy);
                p.quadTo(cx - g * 0.14f, cy - g * 0.14f, cx, cy - g);
                p.close();
                c.drawPath(p, glyph);
                break;
            }
            case "antigravity": {
                // Orbital ring + upward A chevron
                glyph.setStyle(Paint.Style.STROKE);
                glyph.setStrokeWidth(Math.max(1.5f, r * 0.13f));
                RectF oval = new RectF(cx - g, cy - g * 0.42f, cx + g, cy + g * 0.42f);
                c.save();
                c.rotate(-22f, cx, cy);
                c.drawOval(oval, glyph);
                c.restore();
                p.moveTo(cx - g * 0.48f, cy + g * 0.55f);
                p.lineTo(cx, cy - g * 0.72f);
                p.lineTo(cx + g * 0.48f, cy + g * 0.55f);
                c.drawPath(p, glyph);
                break;
            }
            case "hermes": {
                // Winged emblem (twin swept wings + center spear)
                glyph.setStyle(Paint.Style.STROKE);
                glyph.setStrokeWidth(Math.max(1.5f, r * 0.13f));
                p.moveTo(cx - g * 0.95f, cy - g * 0.35f);
                p.quadTo(cx - g * 0.35f, cy - g * 0.05f, cx, cy + g * 0.55f);
                p.quadTo(cx + g * 0.35f, cy - g * 0.05f, cx + g * 0.95f, cy - g * 0.35f);
                c.drawPath(p, glyph);
                p.reset();
                p.moveTo(cx - g * 0.65f, cy - g * 0.65f);
                p.lineTo(cx, cy - g * 0.05f);
                p.lineTo(cx + g * 0.65f, cy - g * 0.65f);
                c.drawPath(p, glyph);
                break;
            }
            case "deepseek": {
                // Stylized whale silhouette + wave tail
                p.moveTo(cx - g * 0.85f, cy + g * 0.2f);
                p.quadTo(cx - g * 0.45f, cy - g * 0.75f, cx + g * 0.35f, cy - g * 0.35f);
                p.quadTo(cx + g * 0.85f, cy - g * 0.1f, cx + g * 0.88f, cy - g * 0.65f);
                p.quadTo(cx + g * 0.95f, cy + g * 0.35f, cx + g * 0.35f, cy + g * 0.52f);
                p.quadTo(cx - g * 0.35f, cy + g * 0.68f, cx - g * 0.85f, cy + g * 0.2f);
                p.close();
                c.drawPath(p, glyph);
                Paint eye = new Paint(Paint.ANTI_ALIAS_FLAG);
                eye.setColor(b.bgTint);
                c.drawCircle(cx - g * 0.35f, cy - g * 0.05f, Math.max(1.2f, r * 0.1f), eye);
                break;
            }
            case "opencode": {
                // Crisp terminal >_
                glyph.setStyle(Paint.Style.STROKE);
                glyph.setStrokeWidth(Math.max(1.6f, r * 0.14f));
                p.moveTo(cx - g * 0.72f, cy - g * 0.45f);
                p.lineTo(cx - g * 0.12f, cy);
                p.lineTo(cx - g * 0.72f, cy + g * 0.45f);
                c.drawPath(p, glyph);
                c.drawLine(cx + g * 0.08f, cy + g * 0.42f, cx + g * 0.78f, cy + g * 0.42f, glyph);
                break;
            }
            case "commandcode": {
                // Command clover ⌘
                glyph.setStyle(Paint.Style.STROKE);
                glyph.setStrokeWidth(Math.max(1.4f, r * 0.12f));
                float s = g * 0.34f;
                c.drawRect(cx - s, cy - s, cx + s, cy + s, glyph);
                float lr = g * 0.28f;
                c.drawCircle(cx - s - lr * 0.65f, cy - s - lr * 0.65f, lr, glyph);
                c.drawCircle(cx + s + lr * 0.65f, cy - s - lr * 0.65f, lr, glyph);
                c.drawCircle(cx - s - lr * 0.65f, cy + s + lr * 0.65f, lr, glyph);
                c.drawCircle(cx + s + lr * 0.65f, cy + s + lr * 0.65f, lr, glyph);
                break;
            }
            case "claude": {
                // Warm 8-ray sunburst
                glyph.setStyle(Paint.Style.STROKE);
                glyph.setStrokeWidth(Math.max(1.6f, r * 0.13f));
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4.0;
                    float len = (i % 2 == 0) ? g * 0.95f : g * 0.68f;
                    c.drawLine(cx, cy, (float) (cx + Math.cos(a) * len), (float) (cy + Math.sin(a) * len), glyph);
                }
                break;
            }
            case "chatgpt": {
                // Hexagonal knot
                glyph.setStyle(Paint.Style.STROKE);
                glyph.setStrokeWidth(Math.max(1.4f, r * 0.12f));
                for (int i = 0; i < 6; i++) {
                    double a = i * Math.PI / 3.0;
                    float px = (float) (cx + Math.cos(a) * g * 0.36f);
                    float py = (float) (cy + Math.sin(a) * g * 0.36f);
                    c.drawCircle(px, py, g * 0.42f, glyph);
                }
                break;
            }
            case "qwen": {
                // Q ring + tail
                glyph.setStyle(Paint.Style.STROKE);
                glyph.setStrokeWidth(Math.max(1.6f, r * 0.14f));
                c.drawCircle(cx, cy - g * 0.05f, g * 0.68f, glyph);
                c.drawLine(cx + g * 0.25f, cy + g * 0.22f, cx + g * 0.85f, cy + g * 0.82f, glyph);
                break;
            }
            case "director": {
                // Director's brass crown
                p.moveTo(cx - g * 0.78f, cy + g * 0.48f);
                p.lineTo(cx - g * 0.85f, cy - g * 0.32f);
                p.lineTo(cx - g * 0.28f, cy + g * 0.08f);
                p.lineTo(cx, cy - g * 0.62f);
                p.lineTo(cx + g * 0.28f, cy + g * 0.08f);
                p.lineTo(cx + g * 0.85f, cy - g * 0.32f);
                p.lineTo(cx + g * 0.78f, cy + g * 0.48f);
                p.close();
                c.drawPath(p, glyph);
                break;
            }
            default: {
                Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
                tp.setColor(b.accentColor);
                tp.setTextSize(r * 1.05f);
                tp.setTextAlign(Paint.Align.CENTER);
                tp.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
                String ch = b.displayName.isEmpty() ? "?" : b.displayName.substring(0, 1).toUpperCase(Locale.US);
                c.drawText(ch, cx, cy + r * 0.36f, tp);
                break;
            }
        }
    }

    public static View createLogoView(Context ctx, String aiName, int sizeDp, boolean redoRing) {
        final int px = Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, sizeDp, ctx.getResources().getDisplayMetrics()));
        View v = new View(ctx) {
            @Override
            protected void onMeasure(int wSpec, int hSpec) {
                setMeasuredDimension(px, px);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                float r = Math.min(getWidth(), getHeight()) * 0.46f;
                drawLogo(canvas, getWidth() * 0.5f, getHeight() * 0.5f, r, aiName, redoRing);
            }
        };
        return v;
    }
}
