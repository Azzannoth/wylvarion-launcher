package cz.wylvarion.elytra;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.util.Vector;

/** Kruh: střed, normála roviny (směr průletu je jedno) a poloměr. */
public final class Ring {
    public final Vector center;
    public final Vector normal;
    public final double radius;

    public Ring(Vector center, Vector normal, double radius) {
        this.center = center.clone();
        this.normal = normal.clone().normalize();
        this.radius = radius;
    }

    /** Proletěl hráč kruhem mezi body a → b? (protnutí roviny uvnitř poloměru) */
    public boolean crossed(Vector a, Vector b, double margin) {
        double da = a.clone().subtract(center).dot(normal);
        double db = b.clone().subtract(center).dot(normal);
        if (Math.abs(da) < 1e-9 && Math.abs(db) < 1e-9) return a.distance(center) <= radius + margin;
        if (da * db > 0) return false;          // obě strany stejné – rovinu neprotnul
        double t = da / (da - db);
        Vector p = a.clone().add(b.clone().subtract(a).multiply(t));
        return p.distance(center) <= radius + margin;
    }

    public void save(ConfigurationSection s) {
        s.set("x", center.getX()); s.set("y", center.getY()); s.set("z", center.getZ());
        s.set("nx", normal.getX()); s.set("ny", normal.getY()); s.set("nz", normal.getZ());
        s.set("r", radius);
    }

    public static Ring load(ConfigurationSection s) {
        return new Ring(new Vector(s.getDouble("x"), s.getDouble("y"), s.getDouble("z")),
                new Vector(s.getDouble("nx"), s.getDouble("ny"), s.getDouble("nz", 1)), s.getDouble("r", 4));
    }
}
