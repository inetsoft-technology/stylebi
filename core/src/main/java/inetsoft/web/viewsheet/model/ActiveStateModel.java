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
package inetsoft.web.viewsheet.model;

import java.io.Serializable;

/**
 * One interaction state that is active on a component: a drill filter, a brush, a zoom or an
 * exclusion. The viewer lists them in the state marker beside the component's toolbar.
 */
public class ActiveStateModel implements Serializable {
   public ActiveStateModel() {
   }

   public ActiveStateModel(String kind, String text, String scope, String source) {
      this(kind, text, scope, source, true);
   }

   public ActiveStateModel(String kind, String text, String scope, String source, boolean own) {
      this.kind = kind;
      this.text = text;
      this.scope = scope;
      this.source = source;
      this.own = own;
   }

   /** One of <tt>drill</tt>, <tt>brush</tt>, <tt>zoom</tt> or <tt>exclude</tt>. */
   public String getKind() {
      return kind;
   }

   /** The values the state holds, for example <tt>Year = 2023</tt>. */
   public String getText() {
      return text;
   }

   /** <tt>dashboard</tt> when other components share the state, <tt>chart</tt> for this one. */
   public String getScope() {
      return scope;
   }

   /** The component whose gesture caused the state; null for a drill filter. */
   public String getSource() {
      return source;
   }

   /**
    * True when the state was set on this component (its own drill filter, brush, zoom or
    * exclusion), false when it reaches the component from another one. The viewer shows a
    * labelled chip for an own state and only the icon for one that merely reaches the component.
    */
   public boolean isOwn() {
      return own;
   }

   private String kind;
   private String text;
   private String scope;
   private String source;
   private boolean own;
}
