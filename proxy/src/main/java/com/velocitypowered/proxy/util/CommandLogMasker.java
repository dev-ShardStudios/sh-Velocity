/*
 * Copyright (C) 2026 Velocity Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.velocitypowered.proxy.util;

import java.util.Locale;
import java.util.Set;

/**
 * Hides the arguments of commands that carry a password or a code (/login, /register, /2fa...)
 * before the command line is logged, so they never reach the console, the log files or the
 * container logs.
 */
public final class CommandLogMasker {

  static final String HIDDEN = "<hidden>";

  private static final Set<String> SENSITIVE = Set.of(
      "login", "l", "log", "register", "reg", "unregister", "changepassword", "changepass",
      "changepw", "cp", "2fa", "totp", "auth", "premium", "email");

  private CommandLogMasker() {
    throw new AssertionError();
  }

  /**
   * Returns the command line to log: as it is, or with its arguments replaced by
   * {@value #HIDDEN} when the command is sensitive.
   *
   * @param command the command line, with or without the leading slash
   * @return the command line safe to log
   */
  public static String mask(String command) {
    String line = command.strip();
    int space = line.indexOf(' ');
    if (space < 0) {
      return command;
    }

    String label = line.substring(0, space);
    String plain = label.startsWith("/") ? label.substring(1) : label;
    int colon = plain.lastIndexOf(':');
    if (colon >= 0) {
      plain = plain.substring(colon + 1);
    }

    if (!SENSITIVE.contains(plain.toLowerCase(Locale.ROOT))) {
      return command;
    }
    return label + " " + HIDDEN;
  }
}
