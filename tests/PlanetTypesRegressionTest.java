import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import solrenewed.SolSystem;

import java.awt.Color;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BiFunction;

/**
 * Checks the 1.5.2 load fix that gives Sol's planets vanilla types (Earth Terran, Jupiter and Saturn Gas Giant,
 * Uranus and Neptune Ice Giant) in saves made with Unknown Skies' types, against campaign API fakes, and that the
 * local game defines those types; does not start or modify a game.
 */
public class PlanetTypesRegressionTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path core = Path.of(Global.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
        String planets = Files.readString(core.resolve("data/config/planets.json"));
        check(planets.matches("(?s).*\"terran\"\\s*:\\s*\\{\\s*\"name\"\\s*:\\s*\"Terran\".*"), "The game's terran type is named Terran");
        check(planets.matches("(?s).*\"gas_giant\"\\s*:\\s*\\{[^}]*\"isGasGiant\"\\s*:\\s*true.*"), "The game's gas_giant type is a gas giant");
        check(planets.matches("(?s).*\"ice_giant\"\\s*:\\s*\\{[^}]*\"isGasGiant\"\\s*:\\s*true.*"), "The game's ice_giant type is a gas giant");

        List<PlanetSpecAPI> templates = new ArrayList<>();
        for (String type : List.of("terran", "gas_giant", "ice_giant", "barren")) {
            Map<String, Object> t = new HashMap<>();
            t.put("PlanetType", type);
            t.put("PlanetColor", new Color(255, 255, 255, 255));
            t.put("AtmosphereColor", new Color(1, 2, 3, 4));
            t.put("CloudColor", new Color(5, 6, 7, 8));
            t.put("Tilt", 20f);
            t.put("Pitch", 30f);
            templates.add(spec(t));
        }
        Global.setSettings(fake(SettingsAPI.class, (name, a) -> {
            if (name.equals("getAllPlanetSpecs")) return templates;
            if (name.equals("getSpriteName")) return "graphics/" + a[0] + "/" + a[1];
            throw unexpected(name);
        }));

        Map<String, Map<String, Object>> state = new HashMap<>();
        Map<String, PlanetAPI> entities = new HashMap<>();
        String[][] old = {
            {"sr_earth", "Earth", "US_continent"},
            {"sr_jupiter", "Jupiter", "US_gas_giant"},
            {"sr_saturn", "Saturn", "US_gas_giantB"},
            {"sr_uranus", "Uranus", "US_iceA"},
            {"sr_neptune", "Neptune", "US_iceB"},
            {"sr_luna", "Luna", "barren"},
        };
        for (String[] p : old) {
            Map<String, Object> s = new HashMap<>();
            s.put("type", p[2]);
            s.put("name", p[1]);
            s.put("changes", 0);
            Map<String, Object> sp = new HashMap<>();
            sp.put("Texture", "graphics/planets/" + p[0].substring(3) + ".jpg");
            s.put("spec", spec(sp));
            state.put(p[0], s);
            entities.put(p[0], planet(s));
        }
        StarSystemAPI sol = fake(StarSystemAPI.class, (name, a) -> {
            if (name.equals("getEntityById")) return entities.get((String) a[0]);
            throw unexpected(name);
        });

        SolSystem.INSTANCE.fixPlanetTypes(sol);
        check("terran".equals(state.get("sr_earth").get("type")), "Earth becomes Terran");
        check("gas_giant".equals(state.get("sr_jupiter").get("type")), "Jupiter becomes a Gas Giant");
        check("gas_giant".equals(state.get("sr_saturn").get("type")), "Saturn becomes a Gas Giant");
        check("ice_giant".equals(state.get("sr_uranus").get("type")), "Uranus becomes an Ice Giant");
        check("ice_giant".equals(state.get("sr_neptune").get("type")), "Neptune becomes an Ice Giant");
        check("barren".equals(state.get("sr_luna").get("type")) && (int) state.get("sr_luna").get("changes") == 0,
            "Planets that already had a vanilla type are left alone");

        for (String id : List.of("sr_earth", "sr_jupiter", "sr_saturn", "sr_uranus", "sr_neptune")) {
            Map<String, Object> s = state.get(id);
            check(("graphics/planets/" + id).equals(s.get("shownTexture")), id + " keeps the Sol texture after the change");
            check(Float.valueOf(30f).equals(s.get("shownPitch")), id + " gets the type's own pitch, not a random one");
        }
        check(new Color(50, 150, 255, 150).equals(state.get("sr_earth").get("shownAtmosphere")), "Earth keeps its blue atmosphere");
        check(new Color(1, 2, 3, 4).equals(state.get("sr_jupiter").get("shownAtmosphere")),
            "Jupiter gets the type's own atmosphere color, as in a new game");
        check(new Color(255, 255, 255, 255).equals(state.get("sr_uranus").get("shownColor")), "No random tint is left on Uranus");
        check("graphics/clouds/sr_clouds_swept".equals(state.get("sr_neptune").get("shownClouds")), "Neptune keeps its own clouds");

        SolSystem.INSTANCE.fixPlanetTypes(sol);
        int total = 0;
        for (Map<String, Object> s : state.values()) total += (int) s.get("changes");
        check(total == 5, "A second load changes nothing");

        entities.remove("sr_saturn");
        state.get("sr_earth").put("type", "US_continent");
        SolSystem.INSTANCE.fixPlanetTypes(sol);
        check("terran".equals(state.get("sr_earth").get("type")), "A missing planet does not stop the others");

        System.out.println("PASS: " + checks + " planet type checks");
    }

    private static PlanetAPI planet(Map<String, Object> s) {
        return fake(PlanetAPI.class, (name, a) -> {
            switch (name) {
                case "getTypeId": return s.get("type");
                case "getName": return s.get("name");
                case "getSpec": return s.get("spec");
                case "changeType": {
                    s.put("type", a[0]);
                    s.put("changes", (int) s.get("changes") + 1);
                    Random r = (Random) a[1];
                    Map<String, Object> sp = new HashMap<>();
                    sp.put("Texture", "graphics/planets/" + a[0] + ".jpg");
                    sp.put("PlanetColor", new Color(r.nextInt(256), r.nextInt(256), r.nextInt(256), 255));
                    sp.put("AtmosphereColor", new Color(9, 9, 9, 9));
                    sp.put("CloudColor", new Color(9, 9, 9, 9));
                    sp.put("Pitch", 99f);
                    sp.put("Tilt", 99f);
                    s.put("spec", spec(sp));
                    return null;
                }
                case "applySpecChanges": {
                    PlanetSpecAPI sp = (PlanetSpecAPI) s.get("spec");
                    s.put("shownTexture", sp.getTexture());
                    s.put("shownPitch", sp.getPitch());
                    s.put("shownAtmosphere", sp.getAtmosphereColor());
                    s.put("shownColor", sp.getPlanetColor());
                    s.put("shownClouds", sp.getCloudTexture());
                    return null;
                }
                default: throw unexpected(name);
            }
        });
    }

    /** A planet spec whose getters and setters read and write the map. */
    private static PlanetSpecAPI spec(Map<String, Object> values) {
        return fake(PlanetSpecAPI.class, (name, a) -> {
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
                default: return handler.apply(method.getName(), a);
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
