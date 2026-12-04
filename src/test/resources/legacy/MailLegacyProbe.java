package com.ultikits.plugins.mailprobe;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemContainerContents;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

/**
 * Produces the legacy fixture committed at
 * {@code src/test/resources/legacy/UltiMail-2.1.0.db} (see the README beside it). Runs on the
 * released UltiMail 2.1.0 under UltiTools-API 6.5.0 on Paper 1.21.11 build 132: it serialises a
 * rich set of item stacks THROUGH THE 6.x MODULE'S OWN {@code MailService#serializeItems} (the
 * very writer whose output 7.x must read), stores them as a real mail row through the module's
 * data operator, and shuts the server down so the SQLite file can be copied closed.
 *
 * <p>Deliberately 1.21-only Bukkit API: it must not touch anything the old server lacks.
 */
public final class MailLegacyProbe extends JavaPlugin {

    public static final String RECEIVER_UUID = "6f1e0a34-0c2e-5a11-9d7b-7c2f4a10b321";
    public static final String RECEIVER_NAME = "LegacyReceiver";
    public static final String SENDER_UUID = "0b7a2ee2-9a1d-4f4f-9f2e-2f0df83f0001";
    public static final String MAIL_ID = "legacy-mail-0001";
    public static final String TEXT_MAIL_ID = "legacy-mail-0002";
    private static final NamespacedKey PROBE_KEY = new NamespacedKey("ultimaillegacyprobe", "marker");

    @Override
    public void onEnable() {
        Bukkit.getScheduler().runTaskLater(this, this::run, 40L);
    }

    private void run() {
        try {
            Object module = loadedMailModule();
            Object service = bean(module, "com.ultikits.plugins.mail.service.MailService");
            Method serialize = serializeMethod(service.getClass());

            ItemStack[] items = expectedItems();
            String payload = (String) serialize.invoke(service, (Object) items);

            Object mail = newMailData(module);
            set(mail, "setId", String.class, MAIL_ID);
            set(mail, "setSenderUuid", String.class, SENDER_UUID);
            set(mail, "setSenderName", String.class, "LegacySender");
            set(mail, "setReceiverUuid", String.class, RECEIVER_UUID);
            set(mail, "setReceiverName", String.class, RECEIVER_NAME);
            set(mail, "setSubject", String.class, "Welcome back, soldier");
            set(mail, "setContent", String.class, "Your 6.x attachments are waiting.\nSecond line.");
            set(mail, "setItems", String.class, payload);
            set(mail, "setCommands", String.class, "[\"home\",\"console:give %player% stone 1\"]");
            set(mail, "setSentTime", long.class, 1750000000000L);

            Object plain = newMailData(module);
            set(plain, "setId", String.class, TEXT_MAIL_ID);
            set(plain, "setSenderUuid", String.class, SENDER_UUID);
            set(plain, "setSenderName", String.class, "LegacySender");
            set(plain, "setReceiverUuid", String.class, RECEIVER_UUID);
            set(plain, "setReceiverName", String.class, RECEIVER_NAME);
            set(plain, "setSubject", String.class, "A text-only letter");
            set(plain, "setContent", String.class, "No attachments here.");
            set(plain, "setSentTime", long.class, 1750000000001L);

            Object operator = dataOperator(module, service);
            Method insert = null;
            for (Method candidate : operator.getClass().getMethods()) {
                if (candidate.getName().equals("insert") && candidate.getParameterCount() == 1) {
                    insert = candidate;
                }
            }
            if (insert == null) {
                throw new IllegalStateException("no insert method on the 6.x data operator");
            }
            insert.invoke(operator, mail);
            insert.invoke(operator, plain);

            verifyRoundTrip(payload, items);
            Files.write(Path.of("legacy-payload.b64"), payload.getBytes(StandardCharsets.UTF_8));
            getLogger().info("LEGACY_MAIL_WRITTEN id=" + MAIL_ID + " payloadBytes="
                    + Base64.getDecoder().decode(payload.replaceAll("\\s", "")).length
                    + " stacks=" + items.length);
            Files.writeString(Path.of("probe.status"), "PASS");
        } catch (Throwable failure) {
            getLogger().log(java.util.logging.Level.SEVERE, "LEGACY_MAIL_PROBE_FAIL", failure);
            try {
                Files.writeString(Path.of("probe.status"), "FAIL: " + failure);
            } catch (Exception ignored) {
                // status file is best-effort; the SEVERE line is the record.
            }
        } finally {
            Bukkit.shutdown();
        }
    }

    private Object loadedMailModule() throws Exception {
        Object core = Bukkit.getPluginManager().getPlugin("UltiTools");
        if (core == null) {
            throw new IllegalStateException("UltiTools (6.x) is not installed on this server");
        }
        Class<?> moduleType = core.getClass().getClassLoader()
                .loadClass("com.ultikits.ultitools.abstracts.UltiToolsPlugin");
        Object manager = moduleType.getMethod("getPluginManager").invoke(null);
        List<?> loaded = (List<?>) manager.getClass().getMethod("getPluginList").invoke(manager);
        return loaded.stream()
                .filter(plugin -> plugin.getClass().getName().equals("com.ultikits.plugins.mail.UltiMail"))
                .findFirst().orElseThrow();
    }

    private Object bean(Object module, String className) throws Exception {
        Object context = module.getClass().getMethod("getContext").invoke(module);
        Class<?> type = module.getClass().getClassLoader().loadClass(className);
        return context.getClass().getMethod("getBean", Class.class).invoke(context, type);
    }

    private Method serializeMethod(Class<?> serviceType) throws Exception {
        Method method = serviceType.getDeclaredMethod("serializeItems", ItemStack[].class);
        method.setAccessible(true);
        return method;
    }

    private Object newMailData(Object module) throws Exception {
        Class<?> type = module.getClass().getClassLoader().loadClass("com.ultikits.plugins.mail.entity.MailData");
        return type.getDeclaredConstructor().newInstance();
    }

    private Object dataOperator(Object module, Object service) throws Exception {
        // The service's own operator — the same DataOperator the 6.x mail writes through.
        Field field = service.getClass().getDeclaredField("dataOperator");
        field.setAccessible(true);
        return field.get(service);
    }

    private static void set(Object target, String setter, Class<?> type, Object value) throws Exception {
        for (Method candidate : target.getClass().getMethods()) {
            if (candidate.getName().equals(setter) && candidate.getParameterCount() == 1
                    && candidate.getParameterTypes()[0].isAssignableFrom(type)) {
                candidate.invoke(target, value);
                return;
            }
        }
        throw new NoSuchMethodException(setter + "(" + type.getName() + ")");
    }

    /** The writer is self-consistent on the OLD server, so a copy of the payload can be checked here too. */
    private void verifyRoundTrip(String payload, ItemStack[] expected) throws Exception {
        byte[] bytes = Base64.getMimeDecoder().decode(payload);
        try (BukkitObjectInputStream input = new BukkitObjectInputStream(new ByteArrayInputStream(bytes))) {
            check("stack count", expected.length, input.readInt());
            for (int index = 0; index < expected.length; index++) {
                Object read = input.readObject();
                check("stack " + index + " equality", expected[index], read);
            }
        }
    }

    static ItemStack[] expectedItems() {
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        ItemMeta swordMeta = sword.getItemMeta();
        swordMeta.setDisplayName("§b§lMail 6.x legacy");
        swordMeta.setLore(List.of("§7第一行", "second line"));
        swordMeta.addEnchant(Enchantment.SHARPNESS, 3, false);
        swordMeta.addEnchant(Enchantment.UNBREAKING, 2, false);
        ((org.bukkit.inventory.meta.Damageable) swordMeta).setDamage(7);
        swordMeta.getPersistentDataContainer().set(PROBE_KEY, PersistentDataType.STRING, "legacy-pdc-v1");
        sword.setItemMeta(swordMeta);

        ItemStack apples = new ItemStack(Material.GOLDEN_APPLE, 7);
        ItemMeta appleMeta = apples.getItemMeta();
        appleMeta.setDisplayName("§eParty Apples");
        appleMeta.getPersistentDataContainer().set(PROBE_KEY, PersistentDataType.INTEGER, 7);
        apples.setItemMeta(appleMeta);

        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta bookMeta = (BookMeta) book.getItemMeta();
        bookMeta.setTitle("Prologue");
        bookMeta.setAuthor("Librarian");
        bookMeta.setPages(List.of("§lChapter One§r\nThe mail survived.", "page two text"));
        book.setItemMeta(bookMeta);

        ItemStack box = new ItemStack(Material.CYAN_SHULKER_BOX);
        ItemMeta boxMeta = box.getItemMeta();
        boxMeta.setDisplayName("§bLoaded Box");
        boxMeta.getPersistentDataContainer().set(PROBE_KEY, PersistentDataType.BYTE, (byte) 1);
        box.setItemMeta(boxMeta);
        box.setData(io.papermc.paper.datacomponent.DataComponentTypes.CONTAINER,
                io.papermc.paper.datacomponent.item.ItemContainerContents.containerContents(
                        java.util.Arrays.asList(new ItemStack[] {
                                new ItemStack(Material.CHEST, 1), ItemStack.empty(), ItemStack.empty(),
                                ItemStack.empty(), ItemStack.empty(), ItemStack.empty(), ItemStack.empty(),
                                ItemStack.empty(), ItemStack.empty(), new ItemStack(Material.STONE, 5) })));

        return new ItemStack[] { sword, apples, book, box, ItemStack.empty(), new ItemStack(Material.DIRT, 3) };
    }

    private static void check(String label, Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
        }
    }
}
