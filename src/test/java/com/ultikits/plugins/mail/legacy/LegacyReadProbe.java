package com.ultikits.plugins.mail.legacy;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemContainerContents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Reads the committed 6.x fixture ({@code src/test/resources/legacy/UltiMail-2.1.0.db}) back
 * through the <b>7.x module's own</b> query and decode paths on the real Paper server and checks
 * every attachment field with zero loss. Loaded as an ordinary Bukkit plugin beside the
 * framework; drives the module only through the framework's public surface and the module
 * classes as loaded by the framework's module classloader (its own copy of {@code MailService}
 * on the test classpath is a different class — same trap as UltiKits' {@code KitsPaperProbe}).
 *
 * <p>Every check logs one {@code LEGACY_MAIL_CHECK label=... result=OK|MISMATCH ...} line; the
 * summary line {@code LEGACY_MAIL_READ_COMPLETE mismatches=N} is what the IT waits for, and the
 * IT additionally pins the {@code LEGACY_MAIL_ROW} field lines verbatim.
 */
public final class LegacyReadProbe extends JavaPlugin implements CommandExecutor {

    static final String RECEIVER_UUID = "6f1e0a34-0c2e-5a11-9d7b-7c2f4a10b321";
    static final String MAIL_ID = "legacy-mail-0001";
    static final String TEXT_MAIL_ID = "legacy-mail-0002";
    private static final NamespacedKey PROBE_KEY = NamespacedKey.fromString("ultimaillegacyprobe:marker");

    private final List<String> mismatches = new ArrayList<>();

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("ultimailstop")) {
            queueCommandsAndStop();
            return true;
        }
        mismatches.clear();
        try {
            readAndCheck();
        } catch (Throwable failure) {
            mismatches.add("read threw " + failure);
            getLogger().log(java.util.logging.Level.SEVERE, "LEGACY_MAIL_READ_THREW", failure);
        }
        getLogger().info("LEGACY_MAIL_READ_COMPLETE mismatches=" + mismatches.size()
                + (mismatches.isEmpty() ? "" : " detail=" + mismatches));
        return true;
    }

    /** Clicks a mail with attached commands and stops the server before the tick that would run them. */
    private void queueCommandsAndStop() {
        try {
            Object service = mailService();
            Object mail = service.getClass().getMethod("getMail", String.class).invoke(service, MAIL_ID);
            Player reader = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class},
                    (proxy, method, arguments) -> switch (method.getName()) {
                        case "getName" -> "LegacyReceiver";
                        case "getUniqueId" -> UUID.fromString(RECEIVER_UUID);
                        case "isConnected" -> true;
                        case "performCommand" -> {
                            getLogger().info("LEGACY_MAIL_COMMAND_RAN " + arguments[0]);
                            yield true;
                        }
                        default -> throw new UnsupportedOperationException(method.toString());
                    });
            service.getClass().getMethod("executeMailCommandsDeferred", Player.class, mail.getClass())
                    .invoke(service, reader, mail);
            mail = service.getClass().getMethod("getMail", String.class).invoke(service, MAIL_ID);
            getLogger().info("LEGACY_MAIL_QUEUED commandsExecuted=" + mail.getClass().getMethod("isCommandsExecuted").invoke(mail));
        } catch (ReflectiveOperationException failure) {
            getLogger().log(java.util.logging.Level.SEVERE, "LEGACY_MAIL_QUEUE_THREW", failure);
        }
        startBroadcast();
        Bukkit.shutdown();
    }

    /** Sends an item to every known player; the test made these writes too slow to finish before the stop. */
    private void startBroadcast() {
        try {
            java.io.File data = new java.io.File(Bukkit.getWorlds().getFirst().getWorldFolder(), "players/data");
            for (java.io.File parent = Bukkit.getWorlds().getFirst().getWorldFolder(); !data.isDirectory();
                    parent = parent.getParentFile()) {
                data = new java.io.File(Objects.requireNonNull(parent, "no player data folder"), "players/data");
            }
            for (int player = 0; player < 1000; player++) {
                try (var file = new java.util.zip.GZIPOutputStream(new java.io.FileOutputStream(
                        new java.io.File(data, UUID.randomUUID() + ".dat")))) {
                    file.write(new byte[]{10, 0, 0, 0}); // An empty compound: a known player without data.
                }
            }
            Object retired = Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{io.papermc.paper.threadedregions.scheduler.EntityScheduler.class},
                    (proxy, method, arguments) -> null);
            Player admin = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class},
                    (proxy, method, arguments) -> switch (method.getName()) {
                        case "getName" -> "BroadcastAdmin";
                        case "getUniqueId" -> UUID.nameUUIDFromBytes("BroadcastAdmin".getBytes());
                        case "locale" -> java.util.Locale.US;
                        case "pointers" -> net.kyori.adventure.pointer.Pointers.empty();
                        case "getScheduler" -> retired;
                        default -> throw new UnsupportedOperationException(method.toString());
                    });
            Object service = mailService();
            Object taken = service.getClass().getMethod("trySendToAll", Player.class, String.class, ItemStack[].class)
                    .invoke(service, admin, "Slow", new ItemStack[]{new ItemStack(Material.DIAMOND, 5)});
            getLogger().info("BROADCAST_STARTED taken=" + taken);
        } catch (ReflectiveOperationException | java.io.IOException | RuntimeException failure) {
            getLogger().log(java.util.logging.Level.SEVERE, "BROADCAST_THREW", failure);
        }
    }

    private Object mailService() throws ReflectiveOperationException {
        Class<?> moduleType = Class.forName("com.ultikits.ultitools.abstracts.UltiToolsPlugin");
        Object manager = moduleType.getMethod("getPluginManager").invoke(null);
        for (Object module : (List<?>) manager.getClass().getMethod("getPluginList").invoke(manager)) {
            if (module.getClass().getName().equals("com.ultikits.plugins.mail.UltiMail")) {
                Object context = moduleType.getMethod("getContext").invoke(module);
                return context.getClass().getMethod("getBean", Class.class).invoke(context,
                        module.getClass().getClassLoader().loadClass("com.ultikits.plugins.mail.service.MailService"));
            }
        }
        throw new ClassNotFoundException("UltiMail module is not loaded by the framework");
    }

    private void readAndCheck() throws Exception {
        Object core = Bukkit.getPluginManager().getPlugin("UltiTools");
        if (core == null) {
            mismatches.add("UltiTools is not installed");
            return;
        }
        Class<?> moduleType = Class.forName("com.ultikits.ultitools.abstracts.UltiToolsPlugin");
        Object manager = moduleType.getMethod("getPluginManager").invoke(null);
        List<?> loaded = (List<?>) manager.getClass().getMethod("getPluginList").invoke(manager);
        Object module = loaded.stream()
                .filter(plugin -> plugin.getClass().getName().equals("com.ultikits.plugins.mail.UltiMail"))
                .findFirst().orElse(null);
        if (module == null) {
            mismatches.add("UltiMail module is not loaded by the framework");
            return;
        }

        Class<?> serviceType = module.getClass().getClassLoader()
                .loadClass("com.ultikits.plugins.mail.service.MailService");
        Object context = moduleType.getMethod("getContext").invoke(module);
        Object service = context.getClass().getMethod("getBean", Class.class).invoke(context, serviceType);

        List<?> inbox = (List<?>) serviceType.getMethod("getInbox", UUID.class)
                .invoke(service, UUID.fromString(RECEIVER_UUID));
        Object mail = inbox.stream().filter(row -> MAIL_ID.equals(idQuietly(row))).findFirst().orElse(null);
        Object plain = inbox.stream().filter(row -> TEXT_MAIL_ID.equals(idQuietly(row))).findFirst().orElse(null);
        check("inbox contains legacy-mail-0001", true, mail != null);
        check("inbox contains legacy-mail-0002", true, plain != null);
        if (mail == null || plain == null) {
            return;
        }

        logRow(mail);
        logRow(plain);

        check("plain row has no items", null, invokeString(plain, "getItems"));
        check("plain row has no commands", null, invokeString(plain, "getCommands"));

        Method deserialize = serviceType.getDeclaredMethod("deserializeItems", String.class);
        deserialize.setAccessible(true);
        ItemStack[] read = (ItemStack[]) deserialize.invoke(service, invokeString(mail, "getItems"));
        check("stack count", 6, read == null ? -1 : read.length);
        if (read == null || read.length != 6) {
            return;
        }
        ItemStack[] expected = expectedItems();
        for (int index = 0; index < expected.length; index++) {
            check("stack " + index + " equals", true, Objects.equals(expected[index], read[index]));
        }
        checkItem(read[0], 0);
        checkContainer(read[3]);
        checkBook(read[2]);
    }

    private void logRow(Object row) throws Exception {
        StringBuilder line = new StringBuilder("LEGACY_MAIL_ROW");
        for (String getter : List.of("getId", "getSenderUuid", "getSenderName", "getReceiverUuid",
                "getReceiverName", "getSubject", "getContent", "getCommands", "getSentTime",
                "isRead", "isClaimed", "isCommandsExecuted")) {
            Object value;
            try {
                value = row.getClass().getMethod(getter).invoke(row);
            } catch (ReflectiveOperationException missing) {
                value = "<no " + getter + ">";
            }
            line.append(' ').append(getter.substring(getter.startsWith("is") ? 2 : 3).toLowerCase())
                    .append('=').append(String.valueOf(value).replace("\n", "\\n"));
        }
        getLogger().info(line.toString());
    }

    private void checkItem(ItemStack stack, int index) {
        ItemMeta meta = stack.getItemMeta();
        check("stack " + index + " material", expectedItems()[index].getType(), stack.getType());
        check("stack " + index + " amount", expectedItems()[index].getAmount(), stack.getAmount());
        check("stack " + index + " maxStackSize", expectedItems()[index].getMaxStackSize(), stack.getMaxStackSize());
        if (expectedItems()[index].isEmpty() && stack.isEmpty()) {
            check("stack " + index + " stays empty", true, true);
            return;
        }
        if (meta == null) {
            mismatches.add("stack " + index + " has no meta");
            return;
        }
        check("stack " + index + " display name",
                expectedItems()[index].getItemMeta().displayName(), meta.displayName());
        List<Component> expectedLore = expectedItems()[index].getItemMeta().lore();
        check("stack " + index + " lore", expectedLore, meta.lore());
        check("stack " + index + " enchantments", expectedItems()[index].getItemMeta().getEnchants(),
                meta.getEnchants());
        check("stack " + index + " damage",
                ((Damageable) expectedItems()[index].getItemMeta()).getDamage(),
                ((Damageable) meta).getDamage());
        Map<String, Object> expectedPdc = new LinkedHashMap<>();
        Map<String, Object> actualPdc = new LinkedHashMap<>();
        for (var key : expectedItems()[index].getItemMeta().getPersistentDataContainer().getKeys()) {
            copyTag(expectedItems()[index].getItemMeta().getPersistentDataContainer(), key, expectedPdc);
        }
        for (var key : meta.getPersistentDataContainer().getKeys()) {
            copyTag(meta.getPersistentDataContainer(), key, actualPdc);
        }
        check("stack " + index + " pdc keys", expectedPdc.keySet(), actualPdc.keySet());
        check("stack " + index + " pdc values", expectedPdc, actualPdc);
    }

    private static void copyTag(org.bukkit.persistence.PersistentDataContainer container,
                                NamespacedKey key, Map<String, Object> into) {
        if (container.has(key, PersistentDataType.STRING)) {
            into.put(key + "/String", container.get(key, PersistentDataType.STRING));
        }
        if (container.has(key, PersistentDataType.INTEGER)) {
            into.put(key + "/Integer", container.get(key, PersistentDataType.INTEGER));
        }
        if (container.has(key, PersistentDataType.BYTE)) {
            into.put(key + "/Byte", container.get(key, PersistentDataType.BYTE));
        }
    }

    private void checkBook(ItemStack book) {
        BookMeta meta = (BookMeta) book.getItemMeta();
        check("book title", "Prologue", PlainTextComponentSerializer.plainText()
                .serialize(Objects.requireNonNullElse(meta.title(), Component.empty())));
        check("book author", "Librarian", PlainTextComponentSerializer.plainText()
                .serialize(Objects.requireNonNullElse(meta.author(), Component.empty())));
        List<Component> pages = meta.pages();
        check("book page 0", "Chapter One\nThe mail survived.", PlainTextComponentSerializer.plainText()
                .serialize(pages.get(0)));
        check("book page 1", "page two text", PlainTextComponentSerializer.plainText()
                .serialize(pages.get(1)));
        check("book page 0 keeps bold", true, LegacyComponentSerializer.legacySection()
                .serialize(pages.get(0)).contains("§l"));
    }

    private void checkContainer(ItemStack box) {
        ItemContainerContents contents = box.getData(DataComponentTypes.CONTAINER);
        check("shulker container present", true, contents != null);
        if (contents == null) {
            return;
        }
        List<ItemStack> inner = contents.contents();
        check("shulker slot 0", new ItemStack(Material.CHEST, 1), inner.get(0));
        check("shulker slot 9", new ItemStack(Material.STONE, 5), inner.get(9));
        for (int slot = 1; slot < 9; slot++) {
            check("shulker slot " + slot + " empty", true, inner.get(slot).isEmpty());
        }
    }

    /** Rebuilds what the released 6.x probe wrote — the same item set, same field values. */
    static ItemStack[] expectedItems() {
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        ItemMeta swordMeta = sword.getItemMeta();
        swordMeta.displayName(component(
                "{extra:[{bold:1b,color:\"aqua\",italic:0b,obfuscated:0b,strikethrough:0b,text:\"Mail 6.x legacy\",underlined:0b}],text:\"\"}"));
        swordMeta.lore(List.of(component(
                        "{extra:[{bold:0b,color:\"gray\",italic:0b,obfuscated:0b,strikethrough:0b,text:\"第一行\",underlined:0b}],text:\"\"}"),
                component("{extra:[\"second line\"],text:\"\"}")));
        swordMeta.addEnchant(Enchantment.SHARPNESS, 3, false);
        swordMeta.addEnchant(Enchantment.UNBREAKING, 2, false);
        ((Damageable) swordMeta).setDamage(7);
        swordMeta.getPersistentDataContainer().set(PROBE_KEY, PersistentDataType.STRING, "legacy-pdc-v1");
        sword.setItemMeta(swordMeta);

        ItemStack apples = new ItemStack(Material.GOLDEN_APPLE, 7);
        ItemMeta appleMeta = apples.getItemMeta();
        appleMeta.displayName(component(
                "{extra:[{bold:0b,color:\"yellow\",italic:0b,obfuscated:0b,strikethrough:0b,text:\"Party Apples\",underlined:0b}],text:\"\"}"));
        appleMeta.getPersistentDataContainer().set(PROBE_KEY, PersistentDataType.INTEGER, 7);
        apples.setItemMeta(appleMeta);

        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta bookMeta = (BookMeta) book.getItemMeta();
        bookMeta.title(Component.text("Prologue"));
        bookMeta.author(Component.text("Librarian"));
        bookMeta.pages(List.of(component(
                        "{extra:[{bold:1b,text:\"Chapter One\"},{bold:0b,italic:0b,obfuscated:0b,strikethrough:0b,text:\"\\nThe mail survived.\",underlined:0b}],text:\"\"}"),
                component("{extra:[\"page two text\"],text:\"\"}")));
        book.setItemMeta(bookMeta);

        ItemStack box = new ItemStack(Material.CYAN_SHULKER_BOX);
        ItemMeta boxMeta = box.getItemMeta();
        boxMeta.displayName(component(
                "{extra:[{bold:0b,color:\"aqua\",italic:0b,obfuscated:0b,strikethrough:0b,text:\"Loaded Box\",underlined:0b}],text:\"\"}"));
        boxMeta.getPersistentDataContainer().set(PROBE_KEY, PersistentDataType.BYTE, (byte) 1);
        box.setItemMeta(boxMeta);
        box.setData(DataComponentTypes.CONTAINER, ItemContainerContents.containerContents(
                List.of(new ItemStack(Material.CHEST, 1), ItemStack.empty(), ItemStack.empty(), ItemStack.empty(),
                        ItemStack.empty(), ItemStack.empty(), ItemStack.empty(), ItemStack.empty(),
                        ItemStack.empty(), new ItemStack(Material.STONE, 5))));

        return new ItemStack[] { sword, apples, book, box, ItemStack.empty(), new ItemStack(Material.DIRT, 3) };
    }

    /** The exact component trees the 6.x server stored (read out of the fixture payload bytes). */
    private static Component component(String snbtJson) {
        // The stored component JSON is NBT-printed: booleans appear as 1b/0b. Normalise to JSON.
        String json = snbtJson.replaceAll("([01])b(?=[,}])", "$1");
        return net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson()
                .deserializeFromTree(com.google.gson.JsonParser.parseString(json));
    }

    private static String idQuietly(Object row) {
        try {
            return invokeString(row, "getId");
        } catch (Exception failure) {
            return null;
        }
    }

    private static String invokeString(Object target, String getter) throws Exception {
        Object value = target.getClass().getMethod(getter).invoke(target);
        return value == null ? null : String.valueOf(value);
    }

    private void check(String label, Object expected, Object actual) {
        if (Objects.equals(expected, actual)) {
            getLogger().info("LEGACY_MAIL_CHECK label=" + label + " result=OK");
        } else {
            mismatches.add(label);
            getLogger().info("LEGACY_MAIL_CHECK label=" + label + " result=MISMATCH expected=" + expected
                    + " actual=" + actual);
        }
    }
}
