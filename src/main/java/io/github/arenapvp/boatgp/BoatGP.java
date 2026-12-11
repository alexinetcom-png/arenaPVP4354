package io.github.arenapvp.boatgp;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public final class BoatGP extends JavaPlugin implements TabExecutor {
    static final String ADMIN = "boatgp.admin";
    private static final List<String> VIEW_COMMANDS = List.of("menu", "help", "list", "info");
    private static final List<String> ADMIN_COMMANDS =
            List.of("create", "color", "member", "remove", "boat", "give");
    static final List<String> BOATS = Arrays.stream(Material.values())
            .filter(Roster::isRacingBoat)
            .map(material -> material.getKey().getKey())
            .sorted().distinct().toList();
    static final Map<String, String> ROLES = Map.of(
            "pilot", "основной пилот", "reserve", "резервный пилот",
            "mechanic", "механик", "manager", "руководитель");

    private Path dataFile;
    private Roster roster;
    private BoatLabels labels;
    private BoatMenu menu;
    private BoatPaint paint;

    record Result(boolean success, Component message) {
        static Result ok(Component message) {
            return new Result(true, message);
        }

        static Result fail(String message) {
            return new Result(false, Component.text(message, NamedTextColor.RED));
        }
    }

    boolean liveryPackConfigured() {
        return paint.configured();
    }

    Roster roster() {
        return roster;
    }

    @Override
    public void onEnable() {
        dataFile = getDataFolder().toPath().resolve("teams.yml");
        try {
            roster = Roster.load(dataFile);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            getLogger().log(Level.SEVERE, "Не удалось прочитать teams.yml. Проверьте файл и перезапустите сервер.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        var command = Objects.requireNonNull(getCommand("boatgp"));
        command.setExecutor(this);
        command.setTabCompleter(this);
        menu = new BoatMenu(this);
        getServer().getPluginManager().registerEvents(menu, this);
        saveDefaultConfig();
        paint = new BoatPaint(this);
        getServer().getPluginManager().registerEvents(paint, this);
        labels = new BoatLabels(paint);
        getServer().getScheduler().runTaskTimer(this, () -> labels.update(roster), 1L, 1L);
    }

    @Override
    public void onDisable() {
        if (menu != null) {
            menu.close();
        }
        if (labels != null) {
            labels.clear();
        }
        if (paint != null) {
            paint.clear();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String alias, String[] args) {
        String action = args.length == 0 ? "menu" : lower(args[0]);
        if (ADMIN_COMMANDS.contains(action)) {
            reply(sender, manage(sender, null, args).message());
            return true;
        }

        switch (action) {
            case "menu" -> {
                if (sender instanceof Player player) {
                    menu.open(player);
                } else {
                    help(sender);
                }
            }
            case "list" -> list(sender);
            case "info" -> info(sender, args);
            default -> help(sender);
        }
        return true;
    }

    Result manage(CommandSender sender, UUID selectedMember, String... args) {
        if (!sender.hasPermission(ADMIN)) {
            return Result.fail("Для этой команды нужно право " + ADMIN + ".");
        }
        return switch (lower(args[0])) {
            case "create" -> create(args);
            case "color" -> color(args);
            case "member" -> member(args, selectedMember);
            case "remove" -> remove(args, selectedMember);
            case "boat" -> boat(args, selectedMember);
            case "give" -> give(sender, args, selectedMember);
            default -> Result.fail("Неизвестное действие BoatGP.");
        };
    }

    Result saveLivery(Player sender, String id, String previousCode, String code) {
        if (!sender.hasPermission(ADMIN)) {
            return Result.fail("Для изменения рисунка нужно право " + ADMIN + ".");
        }
        Roster.Team team = roster.teams().get(id);
        if (team == null) {
            return Result.fail("Команда не найдена.");
        }
        String existing = team.livery() == null ? "" : team.livery().code();
        if (!existing.equals(previousCode)) {
            return Result.fail("Рисунок изменился. Открой форму ещё раз.");
        }
        Livery livery;
        try {
            livery = code.isBlank() ? null : new Livery(code);
        } catch (IllegalArgumentException ex) {
            return Result.fail("Код не подходит. Скопируй полный код из редактора.");
        }
        if (livery != null && !livery.hasPaint(0) && !livery.hasPaint(1)) {
            livery = null;
        }
        Roster next = roster.copy();
        next.teams().put(id, new Roster.Team(team.name(), team.color(), livery));
        return commit(next, Component.text(livery == null ? "Рисунок снят." : "Рисунок сохранён."));
    }

    private Result create(String[] args) {
        if (args.length < 4) {
            return Result.fail("/boatgp create <id> <цвет> <название>");
        }
        String id = lower(args[1]);
        if (!Roster.TEAM_ID.matcher(id).matches()) {
            return Result.fail("ID команды должен содержать от 1 до 24 латинских букв, цифр, дефисов или подчёркиваний.");
        }
        if (roster.teams().containsKey(id)) {
            return Result.fail("Команда с таким ID уже существует.");
        }
        TextColor color = parseColor(args[2]);
        if (color == null) {
            return Result.fail("Укажи цвет Minecraft (например, blue) или HEX (например, #307DFF).");
        }
        String name = String.join(" ", Arrays.copyOfRange(args, 3, args.length)).strip();
        if (name.isBlank() || name.length() > 64) {
            return Result.fail("Название команды должно содержать от 1 до 64 символов.");
        }
        Roster next = roster.copy();
        next.teams().put(id, new Roster.Team(name, color, null));
        return commit(next, Component.text("Создана команда ").append(Component.text(name, color)));
    }

    private Result color(String[] args) {
        if (args.length != 3) {
            return Result.fail("/boatgp color <id> <цвет>");
        }
        String id = lower(args[1]);
        Roster.Team team = roster.teams().get(id);
        if (team == null) {
            return Result.fail("Команда с таким ID не найдена.");
        }
        TextColor color = parseColor(args[2]);
        if (color == null) {
            return Result.fail("Укажи цвет Minecraft (например, blue) или HEX (например, #307DFF).");
        }
        Roster next = roster.copy();
        next.teams().put(id, new Roster.Team(team.name(), color, team.livery()));
        return commit(next, Component.text("Цвет команды обновлён. ").append(Component.text(team.name(), color)));
    }

    private Result member(String[] args, UUID selectedMember) {
        if (args.length < 4 || args.length > 5) {
            return Result.fail("/boatgp member <id> <игрок> <роль> [номер]");
        }
        String id = lower(args[1]);
        Roster.Team team = roster.teams().get(id);
        if (team == null) {
            return Result.fail("Команда с таким ID не найдена.");
        }
        String role = lower(args[3]);
        if (!Roster.ROLE.matcher(role).matches()) {
            return Result.fail("В роли можно использовать до 24 букв, цифр, дефисов и подчёркиваний.");
        }
        boolean driver = Roster.isDriverRole(role);
        if (args.length == 5 && !driver) {
            return Result.fail("Гоночные номера назначаются основным и резервным пилотам.");
        }
        Integer number = null;
        if (args.length == 5) {
            try {
                number = Integer.parseInt(args[4]);
            } catch (NumberFormatException ignored) {
                return Result.fail("Укажи целый номер от 1 до 999.");
            }
            if (number < 1 || number > 999) {
                return Result.fail("Укажи целый номер от 1 до 999.");
            }
        }

        UUID playerId = selectedMember == null ? findMember(args[2]) : selectedMember;
        String name;
        if (playerId != null) {
            Roster.Member existing = roster.members().get(playerId);
            if (existing == null) {
                return Result.fail("Игрока больше нет в составе BoatGP.");
            }
            name = currentName(playerId, existing);
        } else {
            OfflinePlayer player = Bukkit.getPlayerExact(args[2]);
            if (player == null) {
                player = Bukkit.getOfflinePlayerIfCached(args[2]);
            }
            if (player == null) {
                player = Arrays.stream(Bukkit.getOfflinePlayers())
                        .filter(candidate -> args[2].equalsIgnoreCase(candidate.getName()))
                        .findFirst().orElse(null);
            }
            if (player == null || player.getName() == null) {
                return Result.fail("Игрок не найден. Проверь ник или попроси игрока сначала зайти на сервер.");
            }
            playerId = player.getUniqueId();
            name = player.getName();
        }
        Roster.Member previous = roster.members().get(playerId);
        if (previous != null && !previous.team().equals(id)) {
            return Result.fail("Игрок уже в другой команде. Сначала исключи его из прежнего состава.");
        }
        if (driver && number == null && previous != null && selectedMember == null) {
            number = previous.number();
        }
        if (role.equals("pilot") && number == null) {
            return Result.fail("Основному пилоту нужен номер от 1 до 999.");
        }
        if (number != null && roster.numberTaken(number, playerId)) {
            return Result.fail("Номер #" + number + " уже занят.");
        }
        Material boat = previous != null && driver ? previous.boat() : null;
        Roster next = roster.copy();
        next.members().put(playerId, new Roster.Member(name, id, role, number, boat));
        return commit(next, Component.text(name + " · " + roleName(role) + numberLabel(number)));
    }

    private Result remove(String[] args, UUID selectedMember) {
        if (args.length != 2) {
            return Result.fail("/boatgp remove <игрок>");
        }
        UUID playerId = selectedMember == null ? findMember(args[1]) : selectedMember;
        Roster next = roster.copy();
        Roster.Member member = next.members().remove(playerId);
        if (member == null) {
            return Result.fail("Игрока нет в составе BoatGP.");
        }
        return commit(next, Component.text(member.name() + " исключён из состава BoatGP."));
    }

    private Result boat(String[] args, UUID selectedMember) {
        if (args.length != 3) {
            return Result.fail("/boatgp boat <пилот> <тип_лодки>");
        }
        UUID playerId = selectedMember == null ? findMember(args[1]) : selectedMember;
        Roster.Member member = roster.members().get(playerId);
        if (member == null) {
            return Result.fail("Игрока нет в составе BoatGP.");
        }
        if (!member.canDrive()) {
            return Result.fail("Лодку можно назначить только основному или резервному пилоту.");
        }
        Material material = Material.matchMaterial(args[2]);
        if (!Roster.isRacingBoat(material)) {
            return Result.fail("Выбери обычную лодку или бамбуковый плот. Например, birch_boat.");
        }
        Roster next = roster.copy();
        next.members().put(playerId, member.withBoat(material));
        return commit(next, Component.text("Назначена лодка ").append(Component.translatable(material.translationKey())));
    }

    private Result give(CommandSender sender, String[] args, UUID selectedMember) {
        if (args.length != 2) {
            return Result.fail("/boatgp give <пилот>");
        }
        UUID playerId = selectedMember == null ? findMember(args[1]) : selectedMember;
        Roster.Member member = roster.members().get(playerId);
        if (member == null) {
            return Result.fail("Игрока нет в составе BoatGP.");
        }
        if (member.boat() == null) {
            return Result.fail("Сначала назначь пилоту лодку.");
        }
        Player player = Bukkit.getPlayer(playerId);
        if (player == null) {
            return Result.fail("Для выдачи лодки пилот должен быть на сервере.");
        }
        if (!player.getInventory().addItem(new ItemStack(member.boat())).isEmpty()) {
            return Result.fail("У пилота нет места в инвентаре.");
        }
        if (sender != player) {
            reply(player, Component.text("Тебе выдали гоночную лодку."));
        }
        return Result.ok(Component.text("Лодка выдана игроку " + player.getName() + "."));
    }

    private void list(CommandSender sender) {
        if (roster.teams().isEmpty()) {
            reply(sender, Component.text("В BoatGP пока нет команд."));
            return;
        }
        reply(sender, Component.text("Команды BoatGP"));
        roster.teams().forEach((id, team) -> sender.sendMessage(
                Component.text(" • ").append(Component.text(team.name(), team.color()))
                        .append(Component.text(" (" + id + ")"))));
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length != 2) {
            error(sender, "/boatgp info <id>");
            return;
        }
        String id = lower(args[1]);
        Roster.Team team = getTeam(sender, id);
        if (team == null) {
            return;
        }
        reply(sender, Component.text(team.name(), team.color()).append(Component.text(" (" + id + ")")));
        List<Roster.Member> members = roster.members().values().stream()
                .filter(member -> member.team().equals(id)).toList();
        if (members.isEmpty()) {
            sender.sendMessage(Component.text(" В составе пока никого нет."));
        }
        for (Roster.Member member : members) {
            String name = member.name();
            String boat = member.boat() == null ? "" : " · " + member.boat().getKey().getKey();
            sender.sendMessage(Component.text(" • " + name + " · " + roleName(member.role())
                    + numberLabel(member.number()) + boat));
        }
    }

    private void help(CommandSender sender) {
        reply(sender, Component.text("Команды BoatGP"));
        sender.sendMessage("/boatgp menu  —  меню в игре");
        sender.sendMessage("/boatgp list  —  список команд");
        sender.sendMessage("/boatgp info <id>  —  состав команды");
        if (sender.hasPermission(ADMIN)) {
            sender.sendMessage("/boatgp create <id> <цвет> <название>");
            sender.sendMessage("/boatgp color <id> <цвет>");
            sender.sendMessage("/boatgp member <id> <игрок> <роль> [номер]");
            sender.sendMessage("/boatgp boat <пилот> <тип_лодки>");
            sender.sendMessage("/boatgp give <пилот>");
            sender.sendMessage("/boatgp remove <игрок>");
            sender.sendMessage("Роли: pilot, reserve, mechanic, manager или своя роль.");
            sender.sendMessage("Цвет: например, blue или #307DFF.");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            var commands = new ArrayList<>(VIEW_COMMANDS);
            if (sender.hasPermission(ADMIN)) {
                commands.addAll(ADMIN_COMMANDS);
            }
            return matching(commands, args[0]);
        }
        String action = lower(args[0]);
        if (action.equals("info") && args.length == 2) {
            return matching(roster.teams().keySet(), args[1]);
        }
        if (!sender.hasPermission(ADMIN)) {
            return List.of();
        }
        if (args.length == 2 && (action.equals("member") || action.equals("color"))) {
            return matching(roster.teams().keySet(), args[1]);
        }
        if (args.length == 3 && (action.equals("create") || action.equals("color"))) {
            return matching(NamedTextColor.NAMES.keys(), args[2]);
        }
        if (args.length == 3 && action.equals("member")) {
            return matching(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[2]);
        }
        if (args.length == 4 && action.equals("member")) {
            return matching(ROLES.keySet(), args[3]);
        }
        if (args.length == 2 && List.of("boat", "give", "remove").contains(action)) {
            return matching(roster.members().entrySet().stream()
                    .filter(entry -> action.equals("remove") || entry.getValue().canDrive())
                    .map(entry -> currentName(entry.getKey(), entry.getValue())).toList(), args[1]);
        }
        if (args.length == 3 && action.equals("boat")) {
            return matching(BOATS, args[2]);
        }
        return List.of();
    }

    private UUID findMember(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return roster.members().containsKey(online.getUniqueId()) ? online.getUniqueId() : null;
        }
        return roster.members().entrySet().stream()
                .filter(entry -> entry.getValue().name().equalsIgnoreCase(name)
                        || currentName(entry.getKey(), entry.getValue()).equalsIgnoreCase(name))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    static String currentName(UUID uuid, Roster.Member member) {
        Player player = Bukkit.getPlayer(uuid);
        return player == null ? member.name() : player.getName();
    }

    private Roster.Team getTeam(CommandSender sender, String id) {
        Roster.Team team = roster.teams().get(id);
        if (team == null) {
            error(sender, "Команда с таким ID не найдена. Список: /boatgp list.");
        }
        return team;
    }

    private Result commit(Roster next, Component message) {
        try {
            next.save(dataFile);
            roster = next;
            return Result.ok(message);
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Не удалось сохранить teams.yml", e);
            return Result.fail("Изменения не сохранены. Подробности в консоли сервера.");
        }
    }

    private static TextColor parseColor(String value) {
        return Roster.HEX.matcher(value).matches()
                ? TextColor.fromHexString(value) : NamedTextColor.NAMES.value(lower(value));
    }

    static String numberLabel(Integer number) {
        return number == null ? "" : " · #" + number;
    }

    static String roleName(String role) {
        return ROLES.getOrDefault(role, role.replace('_', ' '));
    }

    static String lower(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private static List<String> matching(Iterable<String> values, String prefix) {
        var result = new ArrayList<String>();
        for (String value : values) {
            if (lower(value).startsWith(lower(prefix))) {
                result.add(value);
            }
        }
        result.sort(String.CASE_INSENSITIVE_ORDER);
        return result;
    }

    private static void reply(CommandSender sender, Component message) {
        sender.sendMessage(Component.text("[BoatGP] ", NamedTextColor.AQUA).append(message));
    }

    private static void error(CommandSender sender, String message) {
        reply(sender, Component.text(message, NamedTextColor.RED));
    }
}
