/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.graph.aesthetic;

import inetsoft.graph.data.DataSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

/**
 * This class defines the common API for all texture frames.
 *
 * @version 10.0
 * @author InetSoft Technology
 */
public abstract class TextureFrame extends VisualFrame {
   /**
    * Get the texture for the specified cell.
    * @param data the specified dataset.
    * @param col the name of the specified column.
    * @param row the specified row index.
    */
   public abstract GTexture getTexture(DataSet data, String col, int row);

   /**
    * Get the texture for the specified value.
    */
   public abstract GTexture getTexture(Object val);

   /**
    * Set whether the built-in textures (GTexture.PATTERN_0 to PATTERN_19) of this frame are
    * drawn as the upright patterns of a modern chart. The default is false, which keeps the
    * classic diagonal patterns. Only the frames that hand out the built-in textures
    * (static, categorical and stacked measures) read the flag; the tilt, orientation, grid and
    * linear frames build their own lines and ignore it.
    */
   public void setModernPatterns(boolean modernPatterns) {
      this.modernPatterns = modernPatterns;
   }

   /**
    * Check if the built-in textures are drawn as the upright patterns of a modern chart.
    */
   public boolean isModernPatterns() {
      return modernPatterns;
   }

   /**
    * Map a texture to the one to hand out in the current mode. A classic PATTERN_n singleton is
    * mapped to its modern counterpart when the modern patterns are on. The match is by
    * reference, never equals, so a texture built by a tilt or grid frame stays as it is.
    */
   protected final GTexture modeTexture(GTexture texture) {
      return modernPatterns ? GTexture.modernOf(texture) : texture;
   }

   @Override
   boolean isMultiItem(Method getter) throws Exception {
      try {
         Class[] params = {Object.class};
         return super.isMultiItem(getClass().getMethod("getTexture", params));
      }
      catch(Exception ex) {
         LOG.warn("Failed to determine if frame is a multi-item texture frame", ex);
      }

      return true;
   }

   private boolean modernPatterns = false;
   private static final Logger LOG =
      LoggerFactory.getLogger(TextureFrame.class);
}
