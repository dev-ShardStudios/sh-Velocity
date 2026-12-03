package com.velocitypowered.proxy.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.velocitypowered.api.util.Favicon;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.checkerframework.checker.nullness.qual.Nullable;

public final class SeasonConfig {

  public static final String NORMAL = "normal";
  public static final String CHRISTMAS = "christmas";
  public static final String AUTO = "auto";

  private static final Logger logger = LogManager.getLogger(SeasonConfig.class);
  private static final long REFRESH_MILLIS = 5000L;
  private static final int TIMEOUT_MILLIS = 1000;
  private static final int MAX_REPLY = 64;
  private static final ExecutorService LOOKUPS = Executors.newSingleThreadExecutor(task -> {
    final Thread thread = new Thread(task, "Velocity season lookup");
    thread.setDaemon(true);
    return thread;
  });
  private static final SeasonConfig DISABLED = new SeasonConfig(null, 0, "", "shard:season",
      ZoneId.of("Europe/Rome"), Map.of());

  public record Look(@Nullable Component motd, @Nullable Favicon favicon,
      ShardClientConfig shardClient) {
  }

  private final @Nullable String host;
  private final int port;
  private final String password;
  private final String key;
  private final ZoneId zone;
  private final Map<String, Look> looks;
  private final AtomicBoolean asking = new AtomicBoolean();
  private volatile @Nullable String stored;
  private volatile long checkedAt = Long.MIN_VALUE;
  private volatile boolean warned;

  private SeasonConfig(@Nullable String host, int port, String password, String key, ZoneId zone,
      Map<String, Look> looks) {
    this.host = host;
    this.port = port;
    this.password = password;
    this.key = key;
    this.zone = zone;
    this.looks = looks;
  }

  public static SeasonConfig disabled() {
    return DISABLED;
  }

  public static SeasonConfig read(@Nullable Object section, Path base) {
    if (section == null) {
      return DISABLED;
    }
    final List<String> errors = new ArrayList<>();
    SeasonConfig config = DISABLED;
    if (section instanceof UnmodifiableConfig table) {
      config = parse(table, base, errors);
    } else {
      errors.add("season must be a table: write it as [season]");
    }
    if (errors.isEmpty()) {
      if (config.isEnabled()) {
        logger.info(config.describe());
      }
      return config;
    }
    errors.forEach(logger::error);
    return DISABLED;
  }

  private static SeasonConfig parse(UnmodifiableConfig section, Path base, List<String> errors) {
    String host = null;
    int port = 6379;
    final String redis = text(section, "redis", errors);
    if (redis != null && !redis.isBlank()) {
      final int colon = redis.lastIndexOf(':');
      host = colon < 0 ? redis.trim() : redis.substring(0, colon).trim();
      if (colon >= 0) {
        try {
          port = Integer.parseInt(redis.substring(colon + 1).trim());
        } catch (NumberFormatException e) {
          errors.add("season.redis must be host:port, not " + redis);
        }
      }
    }
    final String password = orEmpty(text(section, "redis-password", errors));
    final String key = text(section, "key", errors);
    final String zoneName = text(section, "zone", errors);
    ZoneId zone = ZoneId.of("Europe/Rome");
    if (zoneName != null) {
      try {
        zone = ZoneId.of(zoneName);
      } catch (DateTimeException e) {
        errors.add("season.zone is not a time zone: " + zoneName);
      }
    }
    final Map<String, Look> looks = new LinkedHashMap<>();
    final Object christmas = section.get(List.of(CHRISTMAS));
    if (christmas instanceof UnmodifiableConfig table) {
      looks.put(CHRISTMAS, look(table, base, errors));
    } else if (christmas != null) {
      errors.add("season.christmas must be a table: write it as [season.christmas]");
    }
    return new SeasonConfig(host, port, password, key == null || key.isBlank() ? "shard:season" : key,
        zone, Map.copyOf(looks));
  }

  private static Look look(UnmodifiableConfig section, Path base, List<String> errors) {
    final String motd = text(section, "motd", errors);
    Component component = null;
    if (motd != null && !motd.isBlank()) {
      try {
        component = MiniMessage.miniMessage().deserialize(motd);
      } catch (RuntimeException e) {
        errors.add("season.christmas.motd is not valid MiniMessage: " + e.getMessage());
      }
    }
    final String faviconName = text(section, "favicon", errors);
    Favicon favicon = null;
    if (faviconName != null && !faviconName.isBlank()) {
      final Path path = base.resolve(faviconName);
      if (!Files.isRegularFile(path)) {
        logger.warn("season.christmas.favicon {} is not a file: the usual favicon stays", faviconName);
      } else {
        try {
          favicon = Favicon.create(path);
        } catch (Exception e) {
          logger.warn("season.christmas.favicon {} is not a 64x64 png ({}): the usual favicon stays",
              faviconName, e.getMessage());
        }
      }
    }
    final Object shard = section.get(List.of("shard-client"));
    final ShardClientConfig shardClient = shard == null
        ? ShardClientConfig.disabled() : ShardClientConfig.read(shard);
    return new Look(component, favicon, shardClient);
  }

  private static @Nullable String text(UnmodifiableConfig section, String key, List<String> errors) {
    final Object value = section.get(List.of(key));
    if (value == null) {
      return null;
    }
    if (!(value instanceof String text)) {
      errors.add("season." + key + " must be a string, not " + value);
      return null;
    }
    return text;
  }

  private static String orEmpty(@Nullable String value) {
    return value == null ? "" : value;
  }

  public static @Nullable String mode(@Nullable String raw) {
    if (raw == null) {
      return null;
    }
    final String value = raw.trim().toLowerCase(Locale.ROOT);
    return NORMAL.equals(value) || CHRISTMAS.equals(value) || AUTO.equals(value) ? value : null;
  }

  public static String byDate(LocalDate date) {
    final int month = date.getMonthValue();
    return month == 12 || month == 1 && date.getDayOfMonth() <= 6 ? CHRISTMAS : NORMAL;
  }

  public static String effective(@Nullable String mode, LocalDate date) {
    final String known = mode(mode);
    return known == null || AUTO.equals(known) ? byDate(date) : known;
  }

  public boolean isEnabled() {
    return !looks.isEmpty();
  }

  public String describe() {
    return "season: " + looks.keySet() + " looks, following " + (host == null
        ? "the date in " + zone : key + " on " + host + ":" + port + " (the date in " + zone
        + " when it is unset or unreachable)");
  }

  public String season() {
    refresh();
    return effective(stored, LocalDate.now(zone));
  }

  public @Nullable Look current() {
    if (looks.isEmpty()) {
      return null;
    }
    return looks.get(season());
  }

  private void refresh() {
    if (host == null) {
      return;
    }
    final long now = System.currentTimeMillis();
    if (now - checkedAt < REFRESH_MILLIS || !asking.compareAndSet(false, true)) {
      return;
    }
    checkedAt = now;
    try {
      LOOKUPS.execute(() -> {
        try {
          stored = get(host, port, password, key);
          warned = false;
        } catch (IOException e) {
          if (!warned) {
            warned = true;
            logger.warn("season: could not read {} on {}:{} ({}), the last known value stays",
                key, host, port, e.getMessage());
          }
        } finally {
          asking.set(false);
        }
      });
    } catch (RuntimeException e) {
      asking.set(false);
    }
  }

  static @Nullable String get(String host, int port, String password, String key)
      throws IOException {
    try (Socket socket = new Socket()) {
      socket.connect(new InetSocketAddress(host, port), TIMEOUT_MILLIS);
      socket.setSoTimeout(TIMEOUT_MILLIS);
      final OutputStream out = socket.getOutputStream();
      final InputStream in = socket.getInputStream();
      if (!password.isEmpty()) {
        write(out, "AUTH", password);
        read(in);
      }
      write(out, "GET", key);
      return read(in);
    }
  }

  private static void write(OutputStream out, String... words) throws IOException {
    final StringBuilder command = new StringBuilder().append('*').append(words.length).append("\r\n");
    for (String word : words) {
      final byte[] bytes = word.getBytes(StandardCharsets.UTF_8);
      command.append('$').append(bytes.length).append("\r\n").append(word).append("\r\n");
    }
    out.write(command.toString().getBytes(StandardCharsets.UTF_8));
    out.flush();
  }

  private static @Nullable String read(InputStream in) throws IOException {
    final int type = in.read();
    final String line = line(in);
    switch (type) {
      case '+':
        return line;
      case '-':
        throw new IOException(line);
      case '$': {
        final int length = Integer.parseInt(line);
        if (length < 0) {
          return null;
        }
        if (length > MAX_REPLY) {
          throw new IOException("reply of " + length + " bytes");
        }
        final byte[] bytes = in.readNBytes(length);
        line(in);
        return new String(bytes, StandardCharsets.UTF_8);
      }
      default:
        throw new IOException("unexpected reply " + (type < 0 ? "end of stream" : (char) type));
    }
  }

  private static String line(InputStream in) throws IOException {
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    int previous = -1;
    while (true) {
      final int next = in.read();
      if (next < 0) {
        throw new IOException("end of stream");
      }
      if (previous == '\r' && next == '\n') {
        final byte[] bytes = out.toByteArray();
        return new String(bytes, 0, bytes.length - 1, StandardCharsets.UTF_8);
      }
      if (out.size() > MAX_REPLY + 16) {
        throw new IOException("reply line too long");
      }
      out.write(next);
      previous = next;
    }
  }
}
