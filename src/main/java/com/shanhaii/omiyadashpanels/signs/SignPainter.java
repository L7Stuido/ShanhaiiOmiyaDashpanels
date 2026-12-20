package com.shanhaii.omiyadashpanels.signs;

import java.awt.*;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.List;

/** One visible face, excluding the fixed frame. The same painter is usable in a headless preview. */
public final class SignPainter {
    private record Fonts(Method screen, Method layout, Method choices) {
        static Fonts find() {
            try {
                var type = Class.forName("com.omiyaplus.railx.board.client.VehicleSignFonts");
                return new Fonts(type.getMethod("screen",String.class,int.class),
                        type.getMethod("layout",String.class,Font.class),type.getMethod("choices"));
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }
    }
    private static final Fonts FONTS = Fonts.find();
    private static final Method REVISION = revisionMethod();

    private static Method revisionMethod() {
        if (FONTS == null) return null;
        try {
            return FONTS.screen.getDeclaringClass().getMethod("revision");
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    static long revision() {
        if (REVISION != null) {
            try {
                return (long)REVISION.invoke(null);
            } catch (ReflectiveOperationException | LinkageError ignored) {}
        }
        return 0;
    }

    public static List<String> choices() {
        if (FONTS != null) {
            try {
                if (FONTS.choices.invoke(null) instanceof List<?> choices)
                    return choices.stream().filter(String.class::isInstance).map(String.class::cast).toList();
            } catch (ReflectiveOperationException | LinkageError ignored) {}
        }
        return List.of("MS Gothic","BIZ UDPGothic","Dialog");
    }

    private static TextLayout shape(Graphics2D g, String text, String fontName) {
        if (FONTS != null) {
            try {
                Font font = (Font) FONTS.screen.invoke(null,fontName,96);
                var layout = (TextLayout) FONTS.layout.invoke(null,text,font);
                if (layout != null) return layout;
            } catch (ReflectiveOperationException | LinkageError ignored) {}
        }
        for (String family : List.of(fontName,"MS Gothic","BIZ UDPGothic","Microsoft YaHei","Dialog")) {
            Font f = new Font(family,Font.PLAIN,96);
            if (f.canDisplayUpTo(text)<0 && (family.equals("Dialog") || !f.getFamily().equals("Dialog")))
                return new TextLayout(text,f,g.getFontRenderContext());
        }
        return new TextLayout(text,new Font(Font.DIALOG,Font.PLAIN,96),g.getFontRenderContext());
    }

    public static BufferedImage paint(SignLayout layout, SignStrip.Face face, int width, int height) {
        var image = new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(layout.paper()));
            g.fillRect(0,0,width,height);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            var fields = face.latin().isBlank() ? layout.single() : layout.bilingual();
            for (var field : fields) {
                String value = field.latin() ? face.latin() : face.local();
                if (value.isBlank()) continue;
                var r = field.rect();
                int x = (int)Math.round(width*r.x()), y = (int)Math.round(height*r.y());
                int w = Math.max(1,(int)Math.round(width*r.width())), h = Math.max(1,(int)Math.round(height*r.height()));
                Graphics2D box = (Graphics2D)g.create(x,y,w,h);
                try {
                    // Keep mixed Han/kana place names in one station-board fallback run.
                    boolean stationFont = layout.role() == SignLayout.Role.DESTINATION && !field.latin()
                            && value.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
                    var text = shape(box,value,stationFont ? "" : field.font());
                    var bounds = text.getBounds();
                    if (bounds.isEmpty()) continue;
                    double scale = Math.min(w/bounds.getWidth(), h/bounds.getHeight());
                    double dx = (w-scale*bounds.getWidth())*align(field.align());
                    double dy = (h-scale*bounds.getHeight())*align(field.verticalAlign());
                    box.translate(dx,dy);
                    box.scale(scale,scale);
                    box.setColor(new Color(field.ink()));
                    text.draw(box,(float)-bounds.getX(),(float)-bounds.getY());
                } finally {
                    box.dispose();
                }
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private static double align(String value) {
        return switch (value) {
            case "left", "top" -> 0;
            case "right", "bottom" -> 1;
            default -> .5;
        };
    }

    private SignPainter() {}
}
