import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import org.lwjgl.util.vector.Vector3f;
import solrenewed.Uni;

import java.awt.Color;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * Checks Sol's planet types: the local game defines every type Sol uses under the name players see (1.5.2, 1.5.3),
 * and Uni.lookLike gives Europa (Cryovolcanic) and Titan (Irradiated) the look of their old types (Rocky Ice, Toxic)
 * against API fakes; does not start or modify a game.
 */
public class PlanetTypesRegressionTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path core = Path.of(Global.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
        String planets = Files.readString(core.resolve("data/config/planets.json"));
        Path source = Path.of("src/solrenewed/SolSystem.kt");
        String sol = Files.readString(source);
        String[][] used = {
            {"sr_mercury", "barren-bombarded", "Barren-Bombarded"}, {"sr_venus", "toxic", "Toxic"},
            {"sr_earth", "terran", "Terran"}, {"sr_luna", "barren", "Barren"}, {"sr_mars", "barren-desert", "Barren-Desert"},
            {"sr_jupiter", "gas_giant", "Gas Giant"}, {"sr_io", "lava", "Volcanic"}, {"sr_europa", "cryovolcanic", "Cryovolcanic"},
            {"sr_ganymede", "rocky_ice", "Rocky Ice"}, {"sr_callisto", "rocky_ice", "Rocky Ice"},
            {"sr_saturn", "gas_giant", "Gas Giant"}, {"sr_titan", "irradiated", "Irradiated"},
            {"sr_uranus", "ice_giant", "Ice Giant"}, {"sr_neptune", "ice_giant", "Ice Giant"},
            {"sr_pluto", "frozen", "Frozen"}, {"sr_charon", "rocky_ice", "Rocky Ice"},
        };
        for (String[] u : used) {
            check(sol.contains("\"" + u[0] + "\", ") && sol.matches("(?s).*\"" + u[0] + "\", \"[^\"]+\", \"" + u[1] + "\".*"),
                u[0] + " is made as " + u[1]);
            check(planets.matches("(?s).*\"" + u[1] + "\"\\s*:\\s*\\{\\s*(#[^\\n]*)?\\s*\"name\"\\s*:\\s*\"" + u[2] + "\".*"),
                "The game names " + u[1] + " " + u[2]);
        }
        check(!sol.matches("(?s).*Uni\\.planet\\([^)]*\"US_.*"), "No Unknown Skies planet types");

        Map<String, Object> rocky = new HashMap<>();
        rocky.put("PlanetType", "rocky_ice");
        rocky.put("PlanetColor", new Color(255, 255, 255, 255));
        rocky.put("IconColor", new Color(155, 155, 155, 255));
        rocky.put("AtmosphereThickness", 0.25f);
        rocky.put("AtmosphereThicknessMin", 12f);
        rocky.put("AtmosphereColor", new Color(100, 100, 100, 155));
        rocky.put("CloudTexture", null);
        rocky.put("CloudColor", new Color(1, 1, 1, 1));
        rocky.put("CloudRotation", 0f);
        rocky.put("GlowTexture", null);
        rocky.put("GlowColor", new Color(2, 2, 2, 2));
        rocky.put("UseReverseLightForGlow", false);
        rocky.put("Tilt", -20f);
        rocky.put("Pitch", 0f);
        rocky.put("Rotation", 3f);
        rocky.put("LightPosition", new Vector3f(-10, -2, 1));
        List<PlanetSpecAPI> templates = List.of(spec(rocky));
        Global.setSettings(fake(SettingsAPI.class, (name, a) -> {
            if (name.equals("getAllPlanetSpecs")) return templates;
            throw unexpected(name);
        }));

        // Europa as made from the cryovolcanic type: blue clouds, thin cyan air, its own light.
        Map<String, Object> europa = new HashMap<>();
        europa.put("PlanetType", "cryovolcanic");
        europa.put("Name", "Cryovolcanic");
        europa.put("CloudTexture", "graphics/planets/clouds_banded01.png");
        europa.put("AtmosphereColor", new Color(130, 220, 230, 90));
        europa.put("AtmosphereThickness", 0.08f);
        europa.put("LightPosition", new Vector3f(-10, 1, 0));
        PlanetSpecAPI europaSpec = spec(europa);
        PlanetAPI planet = fake(PlanetAPI.class, (name, a) -> {
            if (name.equals("getSpec")) return europaSpec;
            throw unexpected(name);
        });

        Uni.INSTANCE.lookLike(planet, "rocky_ice");
        check(europa.get("CloudTexture") == null, "Europa loses the cryovolcanic cloud layer, as a Rocky Ice moon has none");
        check(new Color(100, 100, 100, 155).equals(europa.get("AtmosphereColor")) && Float.valueOf(0.25f).equals(europa.get("AtmosphereThickness")),
            "Europa keeps the Rocky Ice atmosphere");
        Vector3f light = (Vector3f) europa.get("LightPosition");
        check(light.x == -10 && light.y == -2 && light.z == 1, "Europa is lit like before");
        check(new Color(155, 155, 155, 255).equals(europa.get("IconColor")), "Europa's map icon keeps its color");
        check(Float.valueOf(0f).equals(europa.get("Pitch")) && Float.valueOf(-20f).equals(europa.get("Tilt")), "Europa's angles come from Rocky Ice");
        check("cryovolcanic".equals(europa.get("PlanetType")) && "Cryovolcanic".equals(europa.get("Name")),
            "Europa is still a Cryovolcanic world");
        check(rocky.get("LightPosition") != europa.get("LightPosition"), "The game's own Rocky Ice template is not shared or changed");

        Map<String, Object> titan = new HashMap<>();
        titan.put("PlanetColor", new Color(200, 160, 240, 255));
        PlanetSpecAPI titanSpec = spec(titan);
        PlanetAPI titanPlanet = fake(PlanetAPI.class, (name, a) -> {
            if (name.equals("getSpec")) return titanSpec;
            throw unexpected(name);
        });
        Uni.INSTANCE.lookLike(titanPlanet, "no_such_type");
        check(new Color(200, 160, 240, 255).equals(titan.get("PlanetColor")), "An unknown type changes nothing");

        System.out.println("PASS: " + checks + " planet type checks");
    }

    /** A planet spec whose getters and setters read and write the map. */
    private static PlanetSpecAPI spec(Map<String, Object> values) {
        return fake(PlanetSpecAPI.class, (name, a) -> {
            if (name.equals("getLightPosition")) {
                return values.computeIfAbsent("LightPosition", k -> new Vector3f());
            }
            if (name.startsWith("set") && a != null && a.length == 1) {
                values.put(name.substring(3), a[0]);
                return null;
            }
            if (name.startsWith("get")) return values.get(name.substring(3));
            if (name.startsWith("is")) return Boolean.TRUE.equals(values.get(name.substring(2)));
            throw unexpected(name);
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, a) -> {
            switch (method.getName()) {
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == a[0];
                case "toString": return type.getSimpleName();
                default: {
                    Object r = handler.apply(method.getName(), a);
                    if (r == null && method.getReturnType().isPrimitive() && method.getReturnType() != void.class) {
                        if (method.getReturnType() == boolean.class) return false;
                        return 0f;
                    }
                    return r;
                }
            }
        });
    }

    private static RuntimeException unexpected(String name) {
        return new IllegalStateException("Unexpected call: " + name);
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
