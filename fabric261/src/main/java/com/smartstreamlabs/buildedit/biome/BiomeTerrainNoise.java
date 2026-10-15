package com.smartstreamlabs.buildedit.biome;

/** Small deterministic 2D noise source used only while planning a bounded biome conversion. */
final class BiomeTerrainNoise {
    private final long seed;

    BiomeTerrainNoise(long seed) {
        this.seed = seed;
    }

    double fractal(int x, int z, double frequency, int octaves) {
        double value = 0.0D;
        double amplitude = 1.0D;
        double total = 0.0D;
        for (int octave = 0; octave < octaves; octave++) {
            value += value(x * frequency, z * frequency) * amplitude;
            total += amplitude;
            frequency *= 2.0D;
            amplitude *= 0.5D;
        }
        return total == 0.0D ? 0.0D : value / total;
    }

    double ridged(int x, int z, double frequency, int octaves) {
        double value = 0.0D;
        double amplitude = 1.0D;
        double total = 0.0D;
        for (int octave = 0; octave < octaves; octave++) {
            double ridge = 1.0D - Math.abs(value(x * frequency, z * frequency));
            value += (ridge * ridge * 2.0D - 1.0D) * amplitude;
            total += amplitude;
            frequency *= 2.0D;
            amplitude *= 0.5D;
        }
        return total == 0.0D ? 0.0D : value / total;
    }

    double random(int x, int y, int z) {
        long mixed = mix(seed ^ (long) x * 0x9E3779B97F4A7C15L
                ^ (long) y * 0xBF58476D1CE4E5B9L ^ (long) z * 0x94D049BB133111EBL);
        return (double) (mixed >>> 11) * 0x1.0p-53D;
    }

    private double value(double x, double z) {
        int x0 = floor(x);
        int z0 = floor(z);
        double tx = fade(x - x0);
        double tz = fade(z - z0);
        return lerp(lerp(corner(x0, z0), corner(x0 + 1, z0), tx),
                lerp(corner(x0, z0 + 1), corner(x0 + 1, z0 + 1), tx), tz);
    }

    private double corner(int x, int z) {
        return random(x, 0, z) * 2.0D - 1.0D;
    }

    private static int floor(double value) {
        int integer = (int) value;
        return value < integer ? integer - 1 : integer;
    }

    private static double fade(double value) {
        return value * value * value * (value * (value * 6.0D - 15.0D) + 10.0D);
    }

    private static double lerp(double first, double second, double amount) {
        return first + (second - first) * amount;
    }

    private static long mix(long value) {
        value ^= value >>> 30;
        value *= 0xBF58476D1CE4E5B9L;
        value ^= value >>> 27;
        value *= 0x94D049BB133111EBL;
        return value ^ value >>> 31;
    }
}
