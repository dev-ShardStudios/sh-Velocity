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

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CommandLogMaskerTest {

  @Test
  void hidesTheArgumentsOfAuthCommands() {
    assertEquals("login <hidden>", CommandLogMasker.mask("login hunter22"));
    assertEquals("register <hidden>", CommandLogMasker.mask("register hunter22 hunter22"));
    assertEquals("2FA <hidden>", CommandLogMasker.mask("2FA 123456"));
    assertEquals("pulse:login <hidden>", CommandLogMasker.mask("pulse:login hunter22"));
    assertEquals("/changepassword <hidden>", CommandLogMasker.mask("/changepassword old new"));
    assertEquals("auth <hidden>", CommandLogMasker.mask("auth changepass Steve new"));
    assertEquals("l <hidden>", CommandLogMasker.mask("  l hunter22"));
  }

  @Test
  void leavesOtherCommandsAlone() {
    assertEquals("spawn", CommandLogMasker.mask("spawn"));
    assertEquals("login", CommandLogMasker.mask("login"));
    assertEquals("msg Steve /login hunter22", CommandLogMasker.mask("msg Steve /login hunter22"));
    assertEquals("loginx hunter22", CommandLogMasker.mask("loginx hunter22"));
    assertEquals("server lobby", CommandLogMasker.mask("server lobby"));
  }
}
