package com.shanhaii.omiyadashpanels.crew;

/** One pair per driving end. Wire numbers are stable across reordering and old frames use zero. */
public record Uniforms(Style driver, Style conductor) {
    public static final Uniforms DEFAULT = new Uniforms(Style.JAPAN, Style.JAPAN);

    public Uniforms {
        if (driver==null || conductor==null) throw new IllegalArgumentException("乘务制服无效");
    }

    public enum Style {
        JAPAN(0, "日式", "jp", true),
        CHINA(1, "中式", "cn", true),
        GERMANY(2, "德式", "de", false);

        final int id;
        public final String label;
        public final boolean cap;
        public final String driver, conductor;

        Style(int id, String label, String name, boolean cap) {
            this.id = id;
            this.label = label;
            this.cap = cap;
            driver = "textures/crew/"+name+"_driver.png";
            conductor = "textures/crew/"+name+"_conductor.png";
        }

        static Style byId(int id) {
            return switch (id) {
                case 1 -> CHINA;
                case 2 -> GERMANY;
                default -> JAPAN;
            };
        }
    }

    int packed() { return driver.id | conductor.id << 8; }

    static Uniforms unpack(int value) {
        return new Uniforms(Style.byId(value & 255),Style.byId(value >> 8 & 255));
    }
}
