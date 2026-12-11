package io.github.arenapvp.boatgp;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput.MultilineOptions;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput.OptionEntry;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

final class BoatMenu implements Listener {
    private static final int PAGE_SIZE = 8;
    private static final String VIEW = "boatgp.view";
    private static final String OTHER_ROLE = "other_role";
    private static final Component CLOSE = Component.text("Закрыть");
    private static final Component BACK = Component.text("Назад");
    private static final Component SAVE = Component.text("Сохранить", NamedTextColor.GREEN);
    private static final ClickCallback.Options CALLBACK_OPTIONS = ClickCallback.Options.builder()
            .uses(1).lifetime(Duration.ofMinutes(10)).build();
    private static final List<String> ROLE_ORDER = List.of("pilot", "reserve", "mechanic", "manager");
    private static final Map<NamedTextColor, String> COLORS = Map.ofEntries(
            Map.entry(NamedTextColor.BLACK, "Чёрный"),
            Map.entry(NamedTextColor.DARK_BLUE, "Тёмно-синий"),
            Map.entry(NamedTextColor.DARK_GREEN, "Тёмно-зелёный"),
            Map.entry(NamedTextColor.DARK_AQUA, "Бирюзовый"),
            Map.entry(NamedTextColor.DARK_RED, "Тёмно-красный"),
            Map.entry(NamedTextColor.DARK_PURPLE, "Фиолетовый"),
            Map.entry(NamedTextColor.GOLD, "Золотой"),
            Map.entry(NamedTextColor.GRAY, "Серый"),
            Map.entry(NamedTextColor.DARK_GRAY, "Тёмно-серый"),
            Map.entry(NamedTextColor.BLUE, "Синий"),
            Map.entry(NamedTextColor.GREEN, "Зелёный"),
            Map.entry(NamedTextColor.AQUA, "Голубой"),
            Map.entry(NamedTextColor.RED, "Красный"),
            Map.entry(NamedTextColor.LIGHT_PURPLE, "Розовый"),
            Map.entry(NamedTextColor.YELLOW, "Жёлтый"),
            Map.entry(NamedTextColor.WHITE, "Белый"));

    private record Button(Component label, boolean admin, BiConsumer<Player, DialogResponseView> run) {}
    private record TeamPage(String id, int teamsPage, int membersPage) {}
    private record TeamForm(String id, String name, String color, String customColor) {}
    private record MemberForm(String name, String role, String customRole, String number) {}

    private final BoatGP plugin;
    private final Map<UUID, Object> sessions = new HashMap<>();

    BoatMenu(BoatGP plugin) {
        this.plugin = plugin;
    }

    void open(Player player) {
        teams(player, 0, null);
    }

    void close() {
        sessions.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }

    private void teams(Player player, int requestedPage, Component feedback) {
        var entries = List.copyOf(plugin.roster().teams().entrySet());
        int page = page(requestedPage, entries.size());
        var buttons = new ArrayList<Button>();
        if (isAdmin(player)) {
            buttons.add(button(Component.text("Создать команду", NamedTextColor.GREEN), true,
                    viewer -> teamForm(viewer, null, new TeamForm("", "", NamedTextColor.BLUE.asHexString(), ""), null)));
        }
        for (var entry : pageEntries(entries, page)) {
            buttons.add(button(Component.text(entry.getValue().name(), entry.getValue().color()), false,
                    viewer -> team(viewer, new TeamPage(entry.getKey(), page, 0), null)));
        }
        navigation(buttons, page, entries.size(), (viewer, target) -> teams(viewer, target, null));
        Component description = entries.isEmpty() ? Component.text("В чемпионате пока нет команд.") : null;
        show(player, Component.text("BoatGP · Команды", NamedTextColor.AQUA),
                body(feedback, description), List.of(), buttons, button(CLOSE, false, viewer -> {}));
    }

    private void team(Player player, TeamPage target, Component feedback) {
        Roster.Team current = plugin.roster().teams().get(target.id());
        if (current == null) {
            teams(player, target.teamsPage(), BoatGP.Result.fail("Команда не найдена.").message());
            return;
        }

        var entries = plugin.roster().members().entrySet().stream()
                .filter(entry -> entry.getValue().team().equals(target.id())).toList();
        int page = page(target.membersPage(), entries.size());
        var buttons = new ArrayList<Button>();
        if (isAdmin(player)) {
            buttons.add(button(Component.text("Добавить игрока", NamedTextColor.GREEN), true,
                    viewer -> memberForm(viewer, target, null, null, new MemberForm("", "pilot", "", ""), null)));
            buttons.add(button(Component.text("Изменить цвет"), true, viewer -> teamForm(viewer, target,
                    new TeamForm(target.id(), current.name(), current.color().asHexString(), ""), null)));
            buttons.add(button(Component.text("Рисунок на лодке"), true, viewer -> {
                Roster.Team latest = plugin.roster().teams().get(target.id());
                String code = latest.livery() == null ? "" : latest.livery().code();
                liveryForm(viewer, target, code, code, null);
            }));
        }
        for (var entry : pageEntries(entries, page)) {
            Roster.Member member = entry.getValue();
            String name = BoatGP.currentName(entry.getKey(), member);
            buttons.add(button(Component.text(name + BoatGP.numberLabel(member.number()), current.color()), false,
                    viewer -> member(viewer, target, entry.getKey(), null)));
        }
        navigation(buttons, page, entries.size(), (viewer, selected) ->
                team(viewer, new TeamPage(target.id(), target.teamsPage(), selected), null));
        Component description = entries.isEmpty()
                ? Component.text("В составе пока никого нет.")
                : Component.text("Состав команды · " + entries.size(), NamedTextColor.GRAY);
        show(player, Component.text(current.name(), current.color()), body(feedback, description), List.of(), buttons,
                button(BACK, false, viewer -> teams(viewer, target.teamsPage(), null)));
    }

    private void liveryForm(Player player, TeamPage target, String original, String code, Component feedback) {
        var input = DialogInput.text("livery", Component.text("Код рисунка"))
                .initial(code).width(300).maxLength(Livery.CODE_LENGTH)
                .multiline(MultilineOptions.create(8, 76)).build();
        Component hint = Component.text("Раскрась борта в файле boatgp-editor.html и вставь сюда код. Чтобы снять рисунок, очисти поле и нажми «Сохранить».");
        if (!plugin.liveryPackConfigured()) {
            hint = hint.append(Component.newline()).append(Component.text(
                    "Для показа рисунка укажи ссылку на ресурспак в config.yml.", NamedTextColor.YELLOW));
        }
        show(player, Component.text("Рисунок на лодке"), body(feedback, hint), List.of(input),
                List.of(new Button(SAVE, true, (viewer, response) -> {
                    String provided = response.getText("livery");
                    if (provided == null) {
                        liveryForm(viewer, target, original, code, BoatGP.Result.fail("Поле с кодом не получено.").message());
                        return;
                    }
                    String updated = provided.strip();
                    BoatGP.Result result = plugin.saveLivery(viewer, target.id(), original, updated);
                    if (result.success()) {
                        team(viewer, target, result.message());
                    } else {
                        String retry = updated.length() <= Livery.CODE_LENGTH ? updated : code;
                        liveryForm(viewer, target, original, retry, result.message());
                    }
                })), button(BACK, false, viewer -> team(viewer, target, null)));
    }

    private void member(Player player, TeamPage target, UUID id, Component feedback) {
        Roster.Member current = memberInTeam(id, target);
        if (current == null) {
            team(player, target, BoatGP.Result.fail("Игрока больше нет в составе команды.").message());
            return;
        }
        Roster.Team team = plugin.roster().teams().get(target.id());
        String name = BoatGP.currentName(id, current);
        var buttons = new ArrayList<Button>();
        if (isAdmin(player)) {
            buttons.add(button(Component.text("Изменить роль или номер"), true, viewer -> {
                String role = BoatGP.ROLES.containsKey(current.role()) ? current.role() : OTHER_ROLE;
                String customRole = role.equals(OTHER_ROLE) ? current.role() : "";
                String number = current.number() == null ? "" : current.number().toString();
                memberForm(viewer, target, id, current, new MemberForm(name, role, customRole, number), null);
            }));
            if (current.canDrive()) {
                buttons.add(button(Component.text("Выбрать лодку"), true,
                        viewer -> boatForm(viewer, target, id, current, null)));
                if (current.boat() != null) {
                    buttons.add(button(Component.text("Выдать лодку", NamedTextColor.GREEN), true, viewer -> {
                        BoatGP.Result result = manageMember(viewer, target, id, current, "give", name);
                        member(viewer, target, id, result.message());
                    }));
                }
            }
            buttons.add(button(Component.text("Исключить из команды", NamedTextColor.RED), true,
                    viewer -> removeForm(viewer, target, id, current)));
        }
        Component description = Component.text(BoatGP.roleName(current.role()) + BoatGP.numberLabel(current.number()));
        if (current.canDrive()) {
            Component boat = current.boat() == null
                    ? Component.text("Лодка не выбрана")
                    : boatName(current.boat());
            description = description.append(Component.newline()).append(boat);
        }
        show(player, Component.text(name, team.color()), body(feedback, description), List.of(), buttons,
                button(BACK, false, viewer -> team(viewer, target, null)));
    }

    private void teamForm(Player player, TeamPage target, TeamForm values, Component feedback) {
        boolean create = target == null;
        var inputs = new ArrayList<DialogInput>();
        if (create) {
            inputs.add(text("team_name", "Название команды", values.name(), 64));
            inputs.add(text("team_id", "Короткий ID латиницей, например mc", values.id(), 24));
        }
        var colors = new ArrayList<OptionEntry>();
        if (!values.color().isBlank() && COLORS.keySet().stream().noneMatch(color -> color.asHexString().equals(values.color()))
                && Roster.HEX.matcher(values.color()).matches()) {
            colors.add(OptionEntry.create(values.color(),
                    Component.text("Текущий цвет " + values.color(), TextColor.fromHexString(values.color())), true));
        }
        COLORS.entrySet().stream().sorted(Map.Entry.comparingByValue()).forEach(entry -> colors.add(
                OptionEntry.create(entry.getKey().asHexString(), Component.text(entry.getValue(), entry.getKey()),
                        entry.getKey().asHexString().equals(values.color()))));
        inputs.add(DialogInput.singleOption("color", Component.text("Цвет команды"), colors).build());
        inputs.add(text("custom_color", "Свой HEX, например #307DFF (необязательно)", values.customColor(), 7));
        show(player, Component.text(create ? "Создать команду" : "Изменить цвет команды"),
                body(feedback, null), inputs, List.of(new Button(SAVE, true, (viewer, response) -> {
                    var updated = new TeamForm(
                            create ? field(response, "team_id", values.id(), 24) : values.id(),
                            create ? field(response, "team_name", values.name(), 64) : values.name(),
                            field(response, "color", values.color(), 7),
                            field(response, "custom_color", values.customColor(), 7));
                    String color = updated.customColor().isBlank() ? updated.color() : updated.customColor();
                    BoatGP.Result result = create
                            ? plugin.manage(viewer, null, "create", updated.id(), color, updated.name())
                            : plugin.manage(viewer, null, "color", target.id(), color);
                    if (result.success()) {
                        var destination = create ? new TeamPage(BoatGP.lower(updated.id()), 0, 0) : target;
                        team(viewer, destination, result.message());
                    } else {
                        teamForm(viewer, target, updated, result.message());
                    }
                })), button(BACK, false, viewer -> {
                    if (create) {
                        teams(viewer, 0, null);
                    } else {
                        team(viewer, target, null);
                    }
                }));
    }

    private void memberForm(Player player, TeamPage target, UUID id, Roster.Member snapshot,
                            MemberForm values, Component feedback) {
        var inputs = new ArrayList<DialogInput>();
        if (id == null) {
            inputs.add(text("player_name", "Ник игрока", values.name(), 16));
        }
        var roles = new ArrayList<OptionEntry>();
        for (String role : ROLE_ORDER) {
            roles.add(OptionEntry.create(role, Component.text(BoatGP.roleName(role)), role.equals(values.role())));
        }
        roles.add(OptionEntry.create(OTHER_ROLE, Component.text("Своя роль"), OTHER_ROLE.equals(values.role())));
        inputs.add(DialogInput.singleOption("role", Component.text("Роль в команде"), roles).build());
        inputs.add(text("custom_role", "Название своей роли", values.customRole(), 24));
        inputs.add(text("number", "Номер пилота (1–999)", values.number(), 3));
        Component hint = Component.text("Номер обязателен для основного пилота и необязателен для резервного.");
        show(player, Component.text(id == null ? "Добавить игрока" : "Настроить участника · " + values.name()),
                body(feedback, hint), inputs, List.of(new Button(SAVE, true, (viewer, response) -> {
                    var updated = new MemberForm(
                            id == null ? field(response, "player_name", values.name(), 16) : values.name(),
                            field(response, "role", values.role(), 24),
                            field(response, "custom_role", values.customRole(), 24),
                            field(response, "number", values.number(), 3));
                    String role = OTHER_ROLE.equals(updated.role()) ? updated.customRole().replaceAll("\\s+", "_")
                            : updated.role();
                    var args = new ArrayList<>(List.of("member", target.id(), updated.name(), role));
                    if (Roster.isDriverRole(BoatGP.lower(role)) && !updated.number().isBlank()) {
                        args.add(updated.number());
                    }
                    String[] command = args.toArray(String[]::new);
                    BoatGP.Result result = id == null ? plugin.manage(viewer, null, command)
                            : manageMember(viewer, target, id, snapshot, command);
                    if (result.success() && id == null) {
                        team(viewer, target, result.message());
                    } else if (result.success() || (id != null && !snapshot.equals(memberInTeam(id, target)))) {
                        member(viewer, target, id, result.message());
                    } else {
                        memberForm(viewer, target, id, snapshot, updated, result.message());
                    }
                })), button(BACK, false, viewer -> {
                    if (id == null) {
                        team(viewer, target, null);
                    } else {
                        member(viewer, target, id, null);
                    }
                }));
    }

    private void boatForm(Player player, TeamPage target, UUID id, Roster.Member snapshot, Component feedback) {
        String current = snapshot.boat() == null ? BoatGP.BOATS.getFirst() : snapshot.boat().getKey().getKey();
        var choices = BoatGP.BOATS.stream()
                .map(boat -> OptionEntry.create(boat, boatName(Material.matchMaterial(boat)), boat.equals(current)))
                .toList();
        var input = DialogInput.singleOption("boat", Component.text("Тип лодки"), choices).build();
        show(player, Component.text("Выбрать лодку · " + snapshot.name()), body(feedback, null), List.of(input),
                List.of(new Button(SAVE, true, (viewer, response) -> {
                    String selected = field(response, "boat", current, 32);
                    BoatGP.Result result = manageMember(viewer, target, id, snapshot, "boat", snapshot.name(), selected);
                    member(viewer, target, id, result.message());
                })), button(BACK, false, viewer -> member(viewer, target, id, null)));
    }

    private void removeForm(Player player, TeamPage target, UUID id, Roster.Member snapshot) {
        String name = BoatGP.currentName(id, snapshot);
        show(player, Component.text("Исключить из команды"),
                body(null, Component.text("Исключить игрока " + name + " из состава? Его номер освободится.")),
                List.of(), List.of(button(Component.text("Исключить", NamedTextColor.RED), true, viewer -> {
                    BoatGP.Result result = manageMember(viewer, target, id, snapshot, "remove", name);
                    team(viewer, target, result.message());
                })), button(Component.text("Отмена"), false, viewer -> member(viewer, target, id, null)));
    }

    private Roster.Member memberInTeam(UUID id, TeamPage target) {
        Roster.Member member = plugin.roster().members().get(id);
        return member != null && member.team().equals(target.id()) ? member : null;
    }

    private BoatGP.Result manageMember(Player viewer, TeamPage target, UUID id, Roster.Member snapshot,
                                       String... command) {
        if (!snapshot.equals(memberInTeam(id, target))) {
            return BoatGP.Result.fail("Состав изменился. Открой карточку участника ещё раз.");
        }
        return plugin.manage(viewer, id, command);
    }

    private void show(Player player, Component title, List<DialogBody> body, List<DialogInput> inputs,
                      List<Button> buttons, Button exit) {
        if (!player.hasPermission(VIEW)) {
            player.sendMessage(Component.text("Нет права на просмотр BoatGP.", NamedTextColor.RED));
            return;
        }

        UUID owner = player.getUniqueId();
        Object session = new Object();
        sessions.put(owner, session);
        var base = DialogBase.builder(title).body(body).inputs(inputs).pause(false)
                .canCloseWithEscape(true).afterAction(DialogBase.DialogAfterAction.CLOSE).build();
        ActionButton exitAction = bind(exit, owner, session);
        DialogType type = buttons.isEmpty() ? DialogType.notice(exitAction)
                : DialogType.multiAction(buttons.stream().map(button -> bind(button, owner, session)).toList(),
                        exitAction, 1);
        player.showDialog(Dialog.create(factory -> factory.empty().base(base).type(type)));
    }

    private ActionButton bind(Button button, UUID owner, Object session) {
        return ActionButton.create(button.label(), null, 220, DialogAction.customClick((response, audience) -> {
            if (!plugin.isEnabled() || !(audience instanceof Player player) || !owner.equals(player.getUniqueId())) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline() || !sessions.remove(owner, session)) {
                    return;
                }
                if (!player.hasPermission(VIEW) || (button.admin() && !isAdmin(player))) {
                    player.sendMessage(Component.text("У тебя нет прав для этого действия.", NamedTextColor.RED));
                    return;
                }
                button.run().accept(player, response);
            });
        }, CALLBACK_OPTIONS));
    }

    private static boolean isAdmin(Player player) {
        return player.hasPermission(BoatGP.ADMIN);
    }

    private static Button button(Component label, boolean admin, Consumer<Player> run) {
        return new Button(label, admin, (viewer, response) -> run.accept(viewer));
    }

    private static List<DialogBody> body(Component feedback, Component description) {
        var lines = new ArrayList<DialogBody>();
        if (feedback != null) {
            lines.add(DialogBody.plainMessage(feedback, 250));
        }
        if (description != null) {
            lines.add(DialogBody.plainMessage(description, 250));
        }
        return lines;
    }

    private static DialogInput text(String id, String label, String value, int limit) {
        return DialogInput.text(id, Component.text(label)).initial(value).width(240).maxLength(limit).build();
    }

    private static String field(DialogResponseView response, String id, String fallback, int limit) {
        String value = response.getText(id);
        if (value == null) {
            return fallback;
        }
        return value.substring(0, Math.min(value.length(), limit)).strip();
    }

    private static Component boatName(Material material) {
        return Component.translatable(material.translationKey());
    }

    private static int page(int requested, int size) {
        return Math.clamp(requested, 0, Math.max(0, (size - 1) / PAGE_SIZE));
    }

    private static <T> List<T> pageEntries(List<T> entries, int page) {
        int start = page * PAGE_SIZE;
        return entries.subList(start, Math.min(start + PAGE_SIZE, entries.size()));
    }

    private static void navigation(List<Button> buttons, int page, int size, BiConsumer<Player, Integer> openPage) {
        if (page > 0) {
            buttons.add(button(Component.text("← Предыдущая страница"), false,
                    viewer -> openPage.accept(viewer, page - 1)));
        }
        if ((page + 1) * PAGE_SIZE < size) {
            buttons.add(button(Component.text("Следующая страница →"), false,
                    viewer -> openPage.accept(viewer, page + 1)));
        }
    }
}
