package dev.silverwall.orbiscraft.space;

/**
 * Simulación determinista del sistema Sol. No depende de Minecraft: servidor,
 * cielo y mapa calculan las mismas posiciones a partir del tiempo del mundo.
 * El plano orbital es X/Z; Y es la normal de la eclíptica.
 */
public final class OrbitalModel {
    /** Distancia de órbita de la nave, en radios del cuerpo (1.3 = disco de ~50° de radio). */
    private static final double SHIP_ORBIT_RADII = 1.3;

    private OrbitalModel() {
    }

    /**
     * id, textura, color (ARGB), cuerpo padre, radio de órbita (igual que el catálogo),
     * ticks por vuelta, fase inicial, radio del cuerpo y ticks por vuelta de la nave.
     */
    public enum Body {
        SUN("Sol", "sun", 0xFFFFFFFF, null, 0, 0, 0, 7.0, 14400),
        TERRA("Terra", "earth", 0xFFFFFFFF, SUN, 100, 144000, 0.0, 2.2, 7200),
        MARS("Mars", "moon", 0xFFCF7558, SUN, 160, 270000, 2.2, 1.4, 6000),
        JUPITER("Jupiter", "moon", 0xFFD2B17A, SUN, 260, 600000, 4.1, 5.0, 9600),
        LUNA("Luna", "moon", 0xFFFFFFFF, TERRA, 12, 24000, 1.0, 0.8, 4800),
        IO("Io", "moon", 0xFFE6D36A, JUPITER, 10, 14000, 0.5, 0.8, 4800),
        EUROPA("Europa", "moon", 0xFFD9E4EC, JUPITER, 18, 28000, 2.6, 0.75, 4800),
        GANYMEDE("Ganymede", "moon", 0xFFAD9F92, JUPITER, 26, 56000, 4.4, 1.0, 4800);

        public final String label;
        public final String texture;
        public final int color;
        public final Body parent;
        public final double orbit;
        public final double period;
        public final double phase;
        public final double radius;
        public final double shipPeriod;

        Body(String label, String texture, int color, Body parent, double orbit,
             double period, double phase, double radius, double shipPeriod) {
            this.label = label;
            this.texture = texture;
            this.color = color;
            this.parent = parent;
            this.orbit = orbit;
            this.period = period;
            this.phase = phase;
            this.radius = radius;
            this.shipPeriod = shipPeriod;
        }

        public Body root() {
            return parent == null || parent == SUN ? this : parent;
        }

        public static Body byIndex(int index) {
            return index < 0 || index >= values().length ? null : values()[index];
        }
    }

    public record Vec(double x, double y, double z) {
        public Vec add(Vec o) { return new Vec(x + o.x, y + o.y, z + o.z); }
        public Vec sub(Vec o) { return new Vec(x - o.x, y - o.y, z - o.z); }
        public Vec mul(double s) { return new Vec(x * s, y * s, z * s); }
        public double length() { return Math.sqrt(x * x + y * y + z * z); }
        public Vec normalize() {
            double l = length();
            return l < 1.0E-9 ? new Vec(0, 0, 1) : mul(1.0 / l);
        }
        public Vec cross(Vec o) {
            return new Vec(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x);
        }
    }

    /** Un sitio: en órbita de un cuerpo, o (body == null) un punto fijo del espacio. */
    public record Place(Body body, double x, double z) {
        public static Place orbit(Body body) { return new Place(body, 0, 0); }
        public static Place point(double x, double z) { return new Place(null, x, z); }
    }

    /** Rumbo de la nave. durationTicks == 0 significa que está quieta en "to". */
    public record Course(Place from, Place to, long start, long duration) {
        public static final Course HOME = new Course(
                Place.orbit(Body.TERRA), Place.orbit(Body.TERRA), 0, 0);

        public boolean travelling(double time) {
            return duration > 0 && time < start + duration;
        }

        public double progress(double time) {
            if (duration <= 0) return 1.0;
            return Math.max(0.0, Math.min(1.0, (time - start) / duration));
        }
    }

    /** Ejes de la nave en coordenadas del sistema: derecha (+X), arriba (+Y) y frente (-Z). */
    public record Frame(Vec right, Vec up, Vec forward) {
    }

    public static Vec position(Body body, double time) {
        if (body.parent == null) return new Vec(0, 0, 0);
        double angle = body.phase + Math.PI * 2.0 * (time % body.period) / body.period;
        return position(body.parent, time)
                .add(new Vec(Math.cos(angle) * body.orbit, 0, Math.sin(angle) * body.orbit));
    }

    private static double shipAngle(Body body, double time) {
        return Math.PI * 2.0 * (time % body.shipPeriod) / body.shipPeriod;
    }

    public static Vec position(Place place, double time) {
        if (place.body() == null) return new Vec(place.x(), 0, place.z());
        double angle = shipAngle(place.body(), time);
        double distance = place.body().radius * SHIP_ORBIT_RADII;
        return position(place.body(), time)
                .add(new Vec(Math.cos(angle) * distance, 0, Math.sin(angle) * distance));
    }

    /** En órbita el cuerpo queda abajo; en espacio libre la nave queda a nivel con la eclíptica. */
    private static Frame frame(Place place, double time) {
        if (place.body() == null) {
            return new Frame(new Vec(1, 0, 0), new Vec(0, 1, 0), new Vec(0, 0, -1));
        }
        double angle = shipAngle(place.body(), time);
        Vec up = new Vec(Math.cos(angle), 0, Math.sin(angle));
        Vec forward = new Vec(-Math.sin(angle), 0, Math.cos(angle));
        return new Frame(forward.cross(up), up, forward);
    }

    public static Vec shipPosition(Course course, double time) {
        if (!course.travelling(time)) return position(course.to(), time);
        double s = smooth(course.progress(time));
        Body a = course.from().body();
        Body b = course.to().body();
        // Dentro de un mismo sistema (p. ej. Tierra-Luna) se rodea al planeta; si no, al Sol.
        Body centre = a != null && b != null && a.root() == b.root() ? a.root() : Body.SUN;

        Vec fromNow = position(course.from(), time).sub(position(centre, time));
        Vec toNow = position(course.to(), time).sub(position(centre, time));
        Vec fromStart = position(course.from(), course.start()).sub(position(centre, course.start()));
        Vec toStart = position(course.to(), course.start()).sub(position(centre, course.start()));

        double startTurn = wrap(angle(toStart) - angle(fromStart));
        // Se desenrolla respecto a la salida para que no haya saltos a mitad de viaje.
        double turn = startTurn + wrap(angle(toNow) - angle(fromNow) - startTurn);
        double theta = angle(fromNow) + turn * s;
        double r = fromNow.length() + (toNow.length() - fromNow.length()) * s;
        Vec p = position(centre, time).add(new Vec(Math.cos(theta) * r, 0, Math.sin(theta) * r));

        // Si un cuerpo está en medio, la nave pasa por encima con un arco suave.
        double lift = 0;
        for (Body body : Body.values()) {
            Vec offset = p.sub(position(body, time));
            double reach = body.radius * 2.2;
            double k = 1 - (offset.x() * offset.x() + offset.z() * offset.z()) / (reach * reach);
            if (k > 0) lift = Math.max(lift, body.radius * 1.25 * k * k);
        }
        // Vale cero al salir y al llegar, para enlazar con la órbita.
        double window = Math.min(1.0, 16 * s * (1 - s));
        return p.add(new Vec(0, lift * window, 0));
    }

    public static Frame shipFrame(Course course, double time) {
        if (!course.travelling(time)) return frame(course.to(), time);
        double s = smooth(course.progress(time));
        double[] from0 = quaternion(frame(course.from(), course.start()));
        double[] to0 = quaternion(frame(course.to(), course.start()));
        double[] from = sameSide(quaternion(frame(course.from(), time)), from0);
        double[] to = sameSide(quaternion(frame(course.to(), time)), to0);
        if (dot(from0, to0) < 0) to = negate(to);

        double d = Math.max(-1.0, Math.min(1.0, dot(from, to)));
        double omega = Math.acos(d);
        double wa = 1 - s;
        double wb = s;
        if (Math.sin(omega) > 1.0E-4) {
            wa = Math.sin((1 - s) * omega) / Math.sin(omega);
            wb = Math.sin(s * omega) / Math.sin(omega);
        }
        double[] q = new double[4];
        for (int i = 0; i < 4; i++) q[i] = from[i] * wa + to[i] * wb;
        double n = Math.sqrt(dot(q, q));
        double x = q[0] / n, y = q[1] / n, z = q[2] / n, w = q[3] / n;
        // Columnas de la matriz: derecha, arriba y "atrás".
        Vec right = new Vec(1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w));
        Vec up = new Vec(2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w));
        return new Frame(right, up, up.cross(right));
    }

    /** Radio angular (radianes) con el que se ve un cuerpo a cierta distancia. */
    public static double angularRadius(Body body, double distance) {
        double ratio = Math.min(0.94, body.radius / Math.max(1.0E-6, distance));
        return Math.max(0.004, Math.asin(ratio));
    }

    /** Duración del viaje: de 10 a 60 segundos según la distancia. */
    public static long travelTicks(Place from, Place to, long time) {
        double distance = position(to, time).sub(position(from, time)).length();
        return Math.round(Math.max(200, Math.min(1200, 200 + distance * 3.5)));
    }

    private static double[] quaternion(Frame f) {
        double m00 = f.right().x(), m10 = f.right().y(), m20 = f.right().z();
        double m01 = f.up().x(), m11 = f.up().y(), m21 = f.up().z();
        double m02 = -f.forward().x(), m12 = -f.forward().y(), m22 = -f.forward().z();
        double x, y, z, w;
        double trace = m00 + m11 + m22;
        if (trace > 0) {
            double k = Math.sqrt(trace + 1) * 2;
            w = k / 4; x = (m21 - m12) / k; y = (m02 - m20) / k; z = (m10 - m01) / k;
        } else if (m00 > m11 && m00 > m22) {
            double k = Math.sqrt(1 + m00 - m11 - m22) * 2;
            w = (m21 - m12) / k; x = k / 4; y = (m01 + m10) / k; z = (m02 + m20) / k;
        } else if (m11 > m22) {
            double k = Math.sqrt(1 + m11 - m00 - m22) * 2;
            w = (m02 - m20) / k; x = (m01 + m10) / k; y = k / 4; z = (m12 + m21) / k;
        } else {
            double k = Math.sqrt(1 + m22 - m00 - m11) * 2;
            w = (m10 - m01) / k; x = (m02 + m20) / k; y = (m12 + m21) / k; z = k / 4;
        }
        return new double[] {x, y, z, w};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
    }

    private static double[] negate(double[] q) {
        return new double[] {-q[0], -q[1], -q[2], -q[3]};
    }

    private static double[] sameSide(double[] q, double[] reference) {
        return dot(q, reference) < 0 ? negate(q) : q;
    }

    private static double angle(Vec v) {
        return Math.atan2(v.z(), v.x());
    }

    private static double wrap(double a) {
        return Math.atan2(Math.sin(a), Math.cos(a));
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }
}
