package com.smartstreamlabs.buildedit.terrain;

final class TerrainNoise {
    private static final double F2 = 0.5D * (Math.sqrt(3.0D) - 1.0D);
    private static final double G2 = (3.0D - Math.sqrt(3.0D)) / 6.0D;
    private static final int[][] GRADIENTS_2D = {
            {1, 1}, {-1, 1}, {1, -1}, {-1, -1},
            {1, 0}, {-1, 0}, {0, 1}, {0, -1}
    };

    private final long seed;

    TerrainNoise(long seed) {
        this.seed = seed;
    }

    double perlin(double x, double z) {
        int x0 = fastFloor(x);
        int z0 = fastFloor(z);
        double localX = x - x0;
        double localZ = z - z0;
        double fadeX = fade(localX);
        double fadeZ = fade(localZ);

        double n00 = gradientDot(x0, z0, localX, localZ);
        double n10 = gradientDot(x0 + 1, z0, localX - 1.0D, localZ);
        double n01 = gradientDot(x0, z0 + 1, localX, localZ - 1.0D);
        double n11 = gradientDot(x0 + 1, z0 + 1, localX - 1.0D, localZ - 1.0D);
        return lerp(lerp(n00, n10, fadeX), lerp(n01, n11, fadeX), fadeZ);
    }

    double simplex(double x, double z) {
        double skew = (x + z) * F2;
        int i = fastFloor(x + skew);
        int j = fastFloor(z + skew);
        double unskew = (i + j) * G2;
        double x0 = x - (i - unskew);
        double z0 = z - (j - unskew);

        int i1;
        int j1;
        if (x0 > z0) {
            i1 = 1;
            j1 = 0;
        } else {
            i1 = 0;
            j1 = 1;
        }

        double x1 = x0 - i1 + G2;
        double z1 = z0 - j1 + G2;
        double x2 = x0 - 1.0D + 2.0D * G2;
        double z2 = z0 - 1.0D + 2.0D * G2;

        double n0 = simplexCorner(i, j, x0, z0);
        double n1 = simplexCorner(i + i1, j + j1, x1, z1);
        double n2 = simplexCorner(i + 1, j + 1, x2, z2);
        return 70.0D * (n0 + n1 + n2);
    }

    double fractalPerlin(double x, double z, int octaves) {
        double value = 0.0D;
        double amplitude = 0.5D;
        double frequency = 1.0D;
        double normalization = 0.0D;
        for (int octave = 0; octave < octaves; octave++) {
            value += perlin(x * frequency, z * frequency) * amplitude;
            normalization += amplitude;
            frequency *= 2.0D;
            amplitude *= 0.5D;
        }
        return normalization == 0.0D ? 0.0D : value / normalization;
    }

    double fractalSimplex(double x, double z, int octaves) {
        double value = 0.0D;
        double amplitude = 0.55D;
        double frequency = 1.0D;
        double normalization = 0.0D;
        for (int octave = 0; octave < octaves; octave++) {
            value += simplex(x * frequency, z * frequency) * amplitude;
            normalization += amplitude;
            frequency *= 2.0D;
            amplitude *= 0.52D;
        }
        return normalization == 0.0D ? 0.0D : value / normalization;
    }

    double ridged(double x, double z, int octaves) {
        double value = 0.0D;
        double amplitude = 0.55D;
        double frequency = 1.0D;
        double normalization = 0.0D;
        for (int octave = 0; octave < octaves; octave++) {
            double ridge = 1.0D - Math.abs(perlin(x * frequency, z * frequency));
            value += ridge * ridge * amplitude;
            normalization += amplitude;
            frequency *= 2.0D;
            amplitude *= 0.5D;
        }
        return normalization == 0.0D ? 0.0D : value / normalization;
    }

    double random01(int x, int y, int z) {
        long mixed = seed
                ^ (long) x * 0x9E3779B97F4A7C15L
                ^ (long) y * 0xBF58476D1CE4E5B9L
                ^ (long) z * 0x94D049BB133111EBL;
        mixed = mix(mixed);
        return (double) (mixed >>> 11) * 0x1.0p-53D;
    }

    private double gradientDot(int x, int z, double dx, double dz) {
        int[] gradient = GRADIENTS_2D[(int) Math.floorMod(hash(x, z), GRADIENTS_2D.length)];
        return gradient[0] * dx + gradient[1] * dz;
    }

    private double simplexCorner(int x, int z, double dx, double dz) {
        double t = 0.5D - dx * dx - dz * dz;
        if (t < 0.0D) {
            return 0.0D;
        }
        int[] gradient = GRADIENTS_2D[(int) Math.floorMod(hash(x, z), GRADIENTS_2D.length)];
        t *= t;
        return t * t * (gradient[0] * dx + gradient[1] * dz);
    }

    private long hash(int x, int z) {
        return mix(seed ^ (long) x * 0x632BE59BD9B4E019L ^ (long) z * 0x9E3779B97F4A7C15L);
    }

    private static long mix(long value) {
        value ^= value >>> 30;
        value *= 0xBF58476D1CE4E5B9L;
        value ^= value >>> 27;
        value *= 0x94D049BB133111EBL;
        value ^= value >>> 31;
        return value;
    }

    private static int fastFloor(double value) {
        int integer = (int) value;
        return value < integer ? integer - 1 : integer;
    }

    private static double fade(double value) {
        return value * value * value * (value * (value * 6.0D - 15.0D) + 10.0D);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}

