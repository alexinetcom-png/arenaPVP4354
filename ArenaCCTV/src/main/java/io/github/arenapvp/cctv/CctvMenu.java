package io.github.arenapvp.cctv;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

final class CctvMenu implements Listener {
    private static final int PAGE_SIZE = 8;
    private static final ClickCallback.Options CALLBACK = ClickCallback.Options.builder()
            .uses(1).lifetime(Duration.ofMinutes(10)).build();
    private record Button(String label, boolean admin, BiConsumer<Player, DialogResponseView> run) {}
    private final ArenaCCTV plugin;
    private final CameraView view;
    private final Map<UUID, Object> menus = new HashMap<>();

    CctvMenu(ArenaCCTV plugin, CameraView view) {
        this.plugin = plugin;
        this.view = view;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        menus.remove(event.getPlayer().getUniqueId());
    }

    void list(Player player, int requestedPage, String feedback) {
        var cameras = plugin.cameras().values().stream().filter(camera -> plugin.canView(player, camera))
                .sorted(Comparator.comparing(Camera::name, String.CASE_INSENSITIVE_ORDER)).toList();
        int page = Math.clamp(requestedPage, 0, Math.max(0, (cameras.size() - 1) / PAGE_SIZE));
        var buttons = new ArrayList<Button>();
        if (player.hasPermission(ArenaCCTV.ADMIN)) {
            buttons.add(button("Как установить камеру", true, viewer -> show(viewer, "Установка камеры",
                    "Закрой меню, наведи прицел на боковую сторону стены и введи /cctv install.",
                    null, List.of(), List.of(), "Назад", p -> list(p, page, null))));
        }
        int start = page * PAGE_SIZE;
        for (Camera camera : cameras.subList(start, Math.min(start + PAGE_SIZE, cameras.size()))) {
            buttons.add(button(camera.name(), false, viewer -> details(viewer, camera.id(), page, null)));
        }
        if (page > 0) {
            buttons.add(button("← Предыдущая", false, viewer -> list(viewer, page - 1, null)));
        }
        if (start + PAGE_SIZE < cameras.size()) {
            buttons.add(button("Следующая →", false, viewer -> list(viewer, page + 1, null)));
        }
        show(player, "Камеры наблюдения", cameras.isEmpty() ? "Доступных камер пока нет." : null, feedback,
                List.of(), buttons, "Закрыть", viewer -> {});
    }

    void install(Player player, Camera spot, String name, String feedback) {
        var input = DialogInput.text("name", Component.text("Название камеры"))
                .initial(name).width(260).maxLength(40).build();
        show(player, "Новая камера", "Например, «Банк — главный вход».", feedback, List.of(input),
                List.of(new Button("Установить", true, (viewer, response) -> {
                    String value = response.getText("name");
                    if (value == null || value.length() > 40) {
                        install(viewer, spot, name, "Введи название камеры длиной от 1 до 40 символов.");
                        return;
                    }
                    String error = plugin.install(viewer, spot, value);
                    if (error == null) {
                        ArenaCCTV.tell(viewer, "Камера «" + value.strip() + "» установлена.");
                        details(viewer, spot.id(), 0, null);
                    } else {
                        install(viewer, spot, value, error);
                    }
                })), "Отмена", viewer -> list(viewer, 0, null));
    }

    private void details(Player player, String id, int page, String feedback) {
        Camera camera = plugin.cameras().get(id);
        if (camera == null || !plugin.canView(player, camera)) {
            list(player, page, "Камера недоступна.");
            return;
        }
        var buttons = new ArrayList<Button>();
        buttons.add(button("Смотреть", false, viewer -> {
            Camera current = plugin.cameras().get(id);
            if (current == null) {
                list(viewer, page, "Камера недоступна.");
            } else {
                view.open(viewer, current);
            }
        }));
        String description = "WASD — поворот. Shift — выход.";
        if (player.hasPermission(ArenaCCTV.ADMIN)) {
            description += "\nДоступ: " + (camera.restricted() ? "по праву arenacctv.camera." + id
                    : "всем с правом arenacctv.view") + "\nID камеры: " + id;
            buttons.add(button(camera.restricted() ? "Открыть доступ охране" : "Ограничить доступ", true, viewer ->
                    details(viewer, id, page, plugin.toggle(camera) ? null : "Не удалось изменить доступ.")));
            buttons.add(button("Удалить камеру", true, viewer -> confirm(viewer, camera, page)));
        }
        show(player, camera.name(), description, feedback, List.of(), buttons, "Назад",
                viewer -> list(viewer, page, null));
    }

    private void confirm(Player player, Camera camera, int page) {
        show(player, "Удалить камеру", "Удалить «" + camera.name() + "»?", null, List.of(),
                List.of(button("Удалить", true, viewer -> {
                    if (plugin.remove(camera)) {
                        ArenaCCTV.tell(viewer, "Камера удалена.");
                        list(viewer, page, null);
                    } else {
                        details(viewer, camera.id(), page, "Не удалось удалить камеру.");
                    }
                })), "Отмена", viewer -> details(viewer, camera.id(), page, null));
    }

    private void show(Player player, String title, String body, String feedback, List<DialogInput> inputs,
                      List<Button> actions, String back, Consumer<Player> onBack) {
        UUID owner = player.getUniqueId();
        Object marker = new Object();
        menus.put(owner, marker);
        var message = new ArrayList<DialogBody>();
        if (feedback != null) {
            message.add(DialogBody.plainMessage(Component.text(feedback, NamedTextColor.RED), 280));
        }
        if (body != null) {
            message.add(DialogBody.plainMessage(Component.text(body), 280));
        }
        var base = DialogBase.builder(Component.text(title, NamedTextColor.AQUA)).body(message).inputs(inputs)
                .canCloseWithEscape(true).pause(false).afterAction(DialogBase.DialogAfterAction.CLOSE).build();
        var exit = bind(owner, marker, button(back, false, onBack));
        var type = actions.isEmpty() ? DialogType.notice(exit)
                : DialogType.multiAction(actions.stream().map(action -> bind(owner, marker, action)).toList(), exit, 1);
        player.showDialog(Dialog.create(factory -> factory.empty().base(base).type(type)));
    }

    private ActionButton bind(UUID owner, Object marker, Button button) {
        return ActionButton.create(Component.text(button.label()), null, 235,
                DialogAction.customClick((response, audience) -> {
                    if (!plugin.isEnabled() || !(audience instanceof Player player)
                            || !player.getUniqueId().equals(owner)) {
                        return;
                    }
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (!player.isOnline() || !menus.remove(owner, marker) || view.isWatching(player)) {
                            return;
                        }
                        boolean admin = player.hasPermission(ArenaCCTV.ADMIN);
                        if (!admin && (button.admin() || !player.hasPermission(ArenaCCTV.VIEW))) {
                            ArenaCCTV.error(player, "У тебя нет прав на это действие.");
                            return;
                        }
                        button.run().accept(player, response);
                    });
                }, CALLBACK));
    }

    private static Button button(String label, boolean admin, Consumer<Player> action) {
        return new Button(label, admin, (player, ignored) -> action.accept(player));
    }
}
