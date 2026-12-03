package com.velocitypowered.proxy.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class SeasonConfigTest {

  private static final String SHA = "01e4f7dab6b501ddef0b28c3d61e4243b25dcd3d28167e8e8c4f5fccbf17f942";

  private static SeasonConfig read(String toml) {
    final CommentedConfig parsed = new TomlParser().parse(toml);
    return SeasonConfig.read(parsed.get("season"), Path.of("."));
  }

  @Test
  void disabledWithoutSection() {
    assertFalse(SeasonConfig.read(null, Path.of(".")).isEnabled());
    assertFalse(read("motd = \"x\"").isEnabled());
    assertFalse(read("[season]\nredis = \"127.0.0.1:6379\"\n").isEnabled());
    assertNull(SeasonConfig.disabled().current());
  }

  @Test
  void followsTheDateWindow() {
    assertEquals(SeasonConfig.CHRISTMAS, SeasonConfig.byDate(LocalDate.of(2026, 12, 1)));
    assertEquals(SeasonConfig.CHRISTMAS, SeasonConfig.byDate(LocalDate.of(2027, 1, 6)));
    assertEquals(SeasonConfig.NORMAL, SeasonConfig.byDate(LocalDate.of(2027, 1, 7)));
    assertEquals(SeasonConfig.NORMAL, SeasonConfig.byDate(LocalDate.of(2026, 11, 30)));
    assertEquals(SeasonConfig.NORMAL, SeasonConfig.effective("normal", LocalDate.of(2026, 12, 24)));
    assertEquals(SeasonConfig.CHRISTMAS, SeasonConfig.effective(" Christmas ", LocalDate.of(2026, 7, 1)));
    assertEquals(SeasonConfig.CHRISTMAS, SeasonConfig.effective("auto", LocalDate.of(2026, 12, 24)));
    assertEquals(SeasonConfig.NORMAL, SeasonConfig.effective("easter", LocalDate.of(2026, 7, 1)));
    assertEquals(SeasonConfig.NORMAL, SeasonConfig.effective(null, LocalDate.of(2026, 7, 1)));
  }

  @Test
  void readsTheChristmasLook() {
    final SeasonConfig config = read("""
        [season]
        zone = "Europe/Rome"
        [season.christmas]
        motd = "<aqua>Buon Natale"
        [season.christmas.shard-client]
        motd = "<gradient:#9FD8FF:#E6FBFF>ꜱʜᴀʀᴅ</gradient>"
        icon-url = "https://dl.shard.rip/v1/blobs/%s"
        icon-sha256 = "%s"
        """.formatted(SHA, SHA));
    assertTrue(config.isEnabled());
    final SeasonConfig.Look look = config.current();
    if (SeasonConfig.CHRISTMAS.equals(config.season())) {
      assertNotNull(look);
      assertEquals("Buon Natale", PlainTextComponentSerializer.plainText().serialize(look.motd()));
      assertTrue(look.shardClient().isEnabled());
      assertEquals(SHA, look.shardClient().getIcon().sha256());
    } else {
      assertNull(look);
    }
  }

  @Test
  void refusesBrokenSections() {
    assertFalse(read("season = \"christmas\"").isEnabled());
    assertFalse(read("[season]\nzone = \"Mars/Base\"\n[season.christmas]\nmotd = \"x\"\n").isEnabled());
    assertFalse(read("[season]\nredis = \"host:port\"\n[season.christmas]\nmotd = \"x\"\n").isEnabled());
  }

  @Test
  void aMissingFaviconKeepsTheRest() {
    assertTrue(read("[season.christmas]\nmotd = \"x\"\nfavicon = \"missing-icon.png\"\n").isEnabled());
  }

  @Test
  void followsTheKeyOnRedis() throws Exception {
    final String byDate = SeasonConfig.byDate(LocalDate.now(ZoneId.of("Europe/Rome")));
    final String stored = SeasonConfig.CHRISTMAS.equals(byDate) ? SeasonConfig.NORMAL : SeasonConfig.CHRISTMAS;
    final String reply = "$" + stored.length() + "\r\n" + stored + "\r\n";
    try (ServerSocket server = new ServerSocket(0)) {
      final Thread fake = new Thread(() -> {
        while (!server.isClosed()) {
          try (Socket client = server.accept()) {
            client.getInputStream().read(new byte[256]);
            client.getOutputStream().write(reply.getBytes(StandardCharsets.UTF_8));
            client.getOutputStream().flush();
          } catch (IOException e) {
            return;
          }
        }
      });
      fake.setDaemon(true);
      fake.start();
      final SeasonConfig config = read("""
          [season]
          redis = "127.0.0.1:%d"
          [season.christmas]
          motd = "x"
          """.formatted(server.getLocalPort()));
      config.season();
      final long end = System.currentTimeMillis() + 3000;
      while (!stored.equals(config.season()) && System.currentTimeMillis() < end) {
        Thread.sleep(20);
      }
      assertEquals(stored, config.season());
    }
  }

  @Test
  void readsTheKeyFromRedis() throws Exception {
    try (ServerSocket server = new ServerSocket(0)) {
      final Thread fake = new Thread(() -> {
        for (String reply : new String[] {"$9\r\nchristmas\r\n", "$-1\r\n", "-ERR wrong\r\n"}) {
          try (Socket client = server.accept()) {
            final InputStream in = client.getInputStream();
            final byte[] buffer = new byte[256];
            final int read = in.read(buffer);
            final String command = new String(buffer, 0, Math.max(0, read), StandardCharsets.UTF_8);
            if (!command.contains("GET") || !command.contains("shard:season")) {
              return;
            }
            final OutputStream out = client.getOutputStream();
            out.write(reply.getBytes(StandardCharsets.UTF_8));
            out.flush();
          } catch (IOException e) {
            return;
          }
        }
      });
      fake.setDaemon(true);
      fake.start();
      final int port = server.getLocalPort();
      assertEquals("christmas", SeasonConfig.get("127.0.0.1", port, "", "shard:season"));
      assertNull(SeasonConfig.get("127.0.0.1", port, "", "shard:season"));
      assertThrows(IOException.class, () -> SeasonConfig.get("127.0.0.1", port, "", "shard:season"));
    }
  }
}
