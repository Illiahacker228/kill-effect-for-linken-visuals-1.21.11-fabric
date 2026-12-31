package dev.polygonys.killeffect;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("killeffect.json");

    public static final String[] EFFECT_NAMES = {"Цепи", "Отброс", "Подарок"};
    public static final int CHAINS = 0;
    public static final int FLING = 1;
    public static final int GIFT = 2;

    public boolean enabled = true;
    public int effect = CHAINS;
    public int power = 100;    // сила отброса, %
    public boolean crater = true; // пролом в стене
    public boolean furrow = true; // борозда на полу
    public boolean sounds = true;
    public boolean pvpMode = true; // эффект, даже если сервер просто убирает проигравшего
    public int marksTime = 10; // сколько секунд держатся следы
    public int lieTime = 3;    // сколько секунд лежит

    public static Config load() {
        try {
            if (Files.exists(FILE)) {
                Config c = GSON.fromJson(Files.readString(FILE), Config.class);
                if (c != null) {
                    c.effect = Math.floorMod(c.effect, EFFECT_NAMES.length);
                    return c;
                }
            }
        } catch (Exception ignored) {
            // битый конфиг: берём значения по умолчанию
        }
        return new Config();
    }

    public void save() {
        try {
            Files.writeString(FILE, GSON.toJson(this));
        } catch (IOException ignored) {
        }
    }
}
