package com.shanhaii.omiyadashpanels.crew.client;

import com.shanhaii.omiyadashpanels.crew.PlatformEditor;
import net.minecraft.core.BlockPos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class PlatformHistory {
    record Entry(BlockPos origin, CrewDraft draft, long modified, String source) {}

    static void archive(Path file, CrewDraft draft, String source) throws IOException {
        if (draft.marks().stream().noneMatch(m->m.tool().area())) return;
        var name=file.getFileName().toString();
        draft.save(file.getParent().resolve("history").resolve(name.substring(0,name.length()-5)
                +"_"+System.currentTimeMillis()+"_"+source+".json"));
    }

    static List<Entry> find(Path directory, BlockPos hit, BlockPos anchor) throws IOException {
        var result=new ArrayList<Entry>();
        for (var path:List.of(directory,directory.resolve("history"))) {
            if (!Files.isDirectory(path)) continue;
            try (var stream=Files.newDirectoryStream(path,"*.json")) {
                for (var file:stream) {
                    var name=file.getFileName().toString();
                    var fields=name.substring(0,name.length()-5).split("_");
                    if (fields.length!=3 && fields.length!=5) continue;
                    try {
                        var pos=new BlockPos(Integer.parseInt(fields[0]),Integer.parseInt(fields[1]),Integer.parseInt(fields[2]));
                        if (!pos.equals(anchor) && (Math.abs(hit.getX()-pos.getX())>512 ||
                                Math.abs(hit.getZ()-pos.getZ())>512 || Math.abs(hit.getY()-pos.getY())>8)) continue;
                        var local=CrewDraft.load(file);
                        if (local.marks().stream().noneMatch(m->m.tool().area())) continue;
                        if (!pos.equals(anchor) && !pos.equals(hit)) {
                            if (!PlatformEditor.matchesLevel(pos,local.floorOffset(),hit)) continue;
                            if (local.marks().stream().noneMatch(m->m.tool().area() &&
                                    m.contains(hit.getX()-pos.getX(),hit.getZ()-pos.getZ()))) continue;
                        }
                        result.add(new Entry(pos,local,Files.getLastModifiedTime(file).toMillis(),
                                fields.length==3 ? "本地草稿" : fields[4]));
                    } catch (IOException | IllegalArgumentException ignored) {
                        // An unreadable legacy file must not hide other revisions.
                    }
                }
            }
        }
        result.sort(Comparator.comparingLong(Entry::modified).reversed());
        return result;
    }

    static CrewDraft restore(Entry entry, BlockPos target, CrewDraft current) {
        var pos=entry.origin();
        int dx=pos.getX()-target.getX(), dz=pos.getZ()-target.getZ();
        var marks=new ArrayList<CrewDraft.Mark>();
        for (var m:current.marks()) if (!m.tool().area()) marks.add(m);
        for (var m:entry.draft().marks()) if (m.tool().area())
            marks.add(new CrewDraft.Mark(m.tool(),m.x()+dx,m.z()+dz,m.endX()+dx,m.endZ()+dz,m.offsetX(),m.offsetZ()));
        return current.markers(marks).traffic(entry.draft().flow())
                .floor(entry.draft().floorOffset()+16*(pos.getY()-target.getY()));
    }
}
