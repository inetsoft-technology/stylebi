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
package inetsoft.uql.viewsheet.internal.richtitle;

import java.awt.Color;
import java.awt.Font;

/**
 * The resolved text, symbol or badge of one run, with its font and colours.
 */
public final class RunContent {
   /**
    * Text content.
    */
   public RunContent(String text, Font font, Color color) {
      this(RunKind.TEXT, text, font, color, null, null);
   }

   private RunContent(RunKind kind, String text, Font font, Color color, Color fill,
                      SymbolShape shape)
   {
      this.kind = kind;
      this.text = text;
      this.font = font;
      this.color = color;
      this.fill = fill;
      this.shape = shape;
   }

   /**
    * @param shape the resolved shape, never AUTO.
    * @param font the font whose size sizes the symbol.
    */
   public static RunContent symbol(SymbolShape shape, Font font, Color ink) {
      return new RunContent(RunKind.SYMBOL, null, font, ink, null, shape);
   }

   /**
    * @param leading the resolved leading symbol, never AUTO, or null for none.
    */
   public static RunContent badge(String text, Font font, Color ink, Color fill,
                                  SymbolShape leading)
   {
      return new RunContent(RunKind.BADGE, text, font, ink, fill, leading);
   }

   public RunKind getKind() {
      return kind;
   }

   /**
    * @return the text, or null for a symbol.
    */
   public String getText() {
      return text;
   }

   public Font getFont() {
      return font;
   }

   /**
    * @return the text colour, or a symbol's or badge's ink.
    */
   public Color getColor() {
      return color;
   }

   /**
    * @return a badge's pill fill, or null.
    */
   public Color getFill() {
      return fill;
   }

   /**
    * @return a symbol's shape or a badge's leading symbol, or null.
    */
   public SymbolShape getShape() {
      return shape;
   }

   private final RunKind kind;
   private final String text;
   private final Font font;
   private final Color color;
   private final Color fill;
   private final SymbolShape shape;
}
