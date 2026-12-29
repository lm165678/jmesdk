package com.jme3.gde.core.scene.lightmapper;

import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * Reports whole meshes as equal units. Interleaved contexts may finish out of order.
 * Within a mesh GL progress is an estimate over triangle and interpolation passes.
 */
final class BakeProgress {
    private static final Pattern RECORD = Pattern.compile(
            "(Lighting|Bounce|AO) (\\d+)/(\\d+) Geometry (\\d+)/(\\d+) (\\d+)%");
    private final String[] names;
    private final int[] done;
    private String phase;
    private int pass;
    private long total;

    BakeProgress(String[] names) {
        this.names = names;
        done = new int[names.length];
    }

    record Update(int percent, String message) {
    }

    Update parse(String line) {
        var match = RECORD.matcher(line);
        if (!match.matches()) {
            return new Update(line.startsWith("Reusing") ? 84 : 4, line);
        }
        String current = match.group(1);
        int round = Integer.parseInt(match.group(2));
        int rounds = Integer.parseInt(match.group(3));
        int index = Integer.parseInt(match.group(4)) - 1;
        int count = Integer.parseInt(match.group(5));
        int percent = Integer.parseInt(match.group(6));
        if (index < 0 || index >= count || count != done.length || percent > 100
                || round < 1 || round > rounds) {
            throw new IllegalStateException("Invalid worker progress " + line);
        }
        if (!current.equals(phase) || round != pass) {
            phase = current;
            pass = round;
            Arrays.fill(done, 0);
            total = 0;
        }
        total += Math.max(0, percent - done[index]);
        done[index] = Math.max(percent, done[index]);
        double fraction = (pass - 1 + total / (100.0 * count)) / rounds;
        int value = "Lighting".equals(phase) ? 10 + (int) (10 * fraction) : 20 + (int) (65 * fraction);
        String name = names[index];
        return new Update(value, name == null || name.isBlank() ? line : line + "  " + name);
    }
}
