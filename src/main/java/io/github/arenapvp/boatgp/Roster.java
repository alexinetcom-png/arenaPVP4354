package io.github.arenapvp.boatgp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

record Roster(Map<String, Roster.Team> teams, Map<UUID, Roster.Member> members) {
    static final Pattern TEAM_ID = Pattern.compile("[a-z0-9_-]{1,24}");
    static final Pattern ROLE = Pattern.compile("[\\p{L}\\p{N}_-]{1,24}");
    static final Pattern HEX = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

    record Team(String name, TextColor color, Livery livery) {}

    record Member(String name, String team, String role, Integer number, Material boat) {
        boolean canDrive() {
            return isDriverRole(role);
        }

        Member withBoat(Material newBoat) {
            return new Member(name, team, role, number, newBoat);
        }
    }

    static boolean isDriverRole(String role) {
        return role.equals("pilot") || role.equals("reserve");
    }

    static boolean isRacingBoat(Material material) {
        if (material == null || material.isLegacy() || !material.isItem()) {
            return false;
        }
        String id = material.getKey().getKey();
        return id.equals("bamboo_raft") || (id.endsWith("_boat") && !id.endsWith("_chest_boat"));
    }

    static Roster load(Path path) throws IOException, InvalidConfigurationException {
        var roster = new Roster(new LinkedHashMap<>(), new LinkedHashMap<>());
        if (Files.notExists(path)) {
            return roster;
        }

        var yaml = new YamlConfiguration();
        yaml.load(path.toFile());
        if (yaml.getInt("schema") != 1) {
            throw new InvalidConfigurationException("Неизвестный формат teams.yml");
        }
        var teamSection = requireSection(yaml, "teams");
        for (String id : teamSection.getKeys(false)) {
            var entry = requireSection(teamSection, id);
            String name = entry.getString("name", "");
            String color = entry.getString("color", "");
            if (!TEAM_ID.matcher(id).matches() || name.isBlank() || !HEX.matcher(color).matches()) {
                throw new InvalidConfigurationException("Некорректная команда " + id);
            }
            String paint = entry.getString("livery");
            Livery livery = paint == null ? null : new Livery(paint);
            roster.teams().put(id, new Team(name, TextColor.fromHexString(color), livery));
        }

        var memberSection = requireSection(yaml, "members");
        for (String id : memberSection.getKeys(false)) {
            var entry = requireSection(memberSection, id);
            String name = entry.getString("name", "");
            String team = entry.getString("team", "");
            String role = entry.getString("role", "");
            Integer number = entry.contains("number") ? entry.getInt("number", -1) : null;
            String boatId = entry.getString("boat");
            Material boat = boatId == null ? null : Material.matchMaterial(boatId);
            if (!USERNAME.matcher(name).matches() || !roster.teams().containsKey(team)
                    || !ROLE.matcher(role).matches()
                    || (role.equals("pilot") && number == null)
                    || (number != null && (!isDriverRole(role) || number < 1 || number > 999
                        || roster.numberTaken(number, null)))
                    || (boatId != null && (!isDriverRole(role) || !isRacingBoat(boat)))) {
                throw new InvalidConfigurationException("Некорректный участник " + id);
            }
            roster.members().put(UUID.fromString(id), new Member(name, team, role, number, boat));
        }
        return roster;
    }

    private static ConfigurationSection requireSection(ConfigurationSection source, String key)
            throws InvalidConfigurationException {
        var section = source.getConfigurationSection(key);
        if (section == null) {
            throw new InvalidConfigurationException("Не найден раздел " + key);
        }
        return section;
    }

    boolean numberTaken(int number, UUID except) {
        return members.entrySet().stream().anyMatch(entry ->
                !entry.getKey().equals(except) && Integer.valueOf(number).equals(entry.getValue().number()));
    }

    Roster copy() {
        return new Roster(new LinkedHashMap<>(teams), new LinkedHashMap<>(members));
    }

    void save(Path path) throws IOException {
        var yaml = new YamlConfiguration();
        yaml.set("schema", 1);
        var teamSection = yaml.createSection("teams");
        teams.forEach((id, team) -> {
            var entry = teamSection.createSection(id);
            entry.set("name", team.name());
            entry.set("color", team.color().asHexString());
            if (team.livery() != null) {
                entry.set("livery", team.livery().code());
            }
        });
        var memberSection = yaml.createSection("members");
        members.forEach((id, member) -> {
            var entry = memberSection.createSection(id.toString());
            entry.set("name", member.name());
            entry.set("team", member.team());
            entry.set("role", member.role());
            entry.set("number", member.number());
            if (member.boat() != null) {
                entry.set("boat", member.boat().getKey().getKey());
            }
        });

        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), "teams-", ".tmp");
        try {
            yaml.save(temporary.toFile());
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
