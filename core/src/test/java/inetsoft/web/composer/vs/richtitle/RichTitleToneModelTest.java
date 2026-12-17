/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.web.composer.vs.richtitle;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("core")
class RichTitleToneModelTest {
   @Test
   void theTableFollowsTheTones() {
      List<RichTitleToneModel> all = RichTitleToneModel.all();

      assertEquals(5, all.size());
      assertEquals("good", all.get(0).getName());
      assertEquals("bad", all.get(1).getName());
      assertEquals("warning", all.get(2).getName());
      assertEquals("neutral", all.get(3).getName());
      assertEquals("muted", all.get(4).getName());
      assertEquals("#19766d", all.get(0).getLightInk());
      assertEquals("#3d3b41", all.get(4).getDarkFill());
   }
}
