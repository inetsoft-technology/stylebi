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
package inetsoft.uql.viewsheet.graph.aesthetic;

import inetsoft.graph.aesthetic.GTexture;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82588: the id of a built-in texture (used by the Excel export and the saved asset) is the
 * same for the classic singleton and its modern counterpart.
 */
@Tag("core")
class TextureFrameWrapperIdTest {
   @Test
   void classicAndModernTexturesHaveTheSameId() {
      GTexture[] all = {
         GTexture.PATTERN_0, GTexture.PATTERN_1, GTexture.PATTERN_2, GTexture.PATTERN_3,
         GTexture.PATTERN_4, GTexture.PATTERN_5, GTexture.PATTERN_6, GTexture.PATTERN_7,
         GTexture.PATTERN_8, GTexture.PATTERN_9, GTexture.PATTERN_10, GTexture.PATTERN_11,
         GTexture.PATTERN_12, GTexture.PATTERN_13, GTexture.PATTERN_14, GTexture.PATTERN_15,
         GTexture.PATTERN_16, GTexture.PATTERN_17, GTexture.PATTERN_18, GTexture.PATTERN_19 };

      for(int i = 0; i < all.length; i++) {
         assertEquals(i, TextureFrameWrapper.getID(all[i]));
         assertEquals(i, TextureFrameWrapper.getID(GTexture.modernOf(all[i])));
         assertSame(all[i], TextureFrameWrapper.getGTexture(i));
      }
   }

   @Test
   void anEqualTextureStillFindsItsIdAndAnUnknownOneDoesNot() {
      assertEquals(12, TextureFrameWrapper.getID(new GTexture(3, 3 * Math.PI / 4, 1)));
      assertEquals(-1, TextureFrameWrapper.getID(new GTexture(7, 0.3, 1)));
      assertEquals(-1, TextureFrameWrapper.getID(null));
   }
}
