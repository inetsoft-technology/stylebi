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
package inetsoft.web.composer.command;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import org.immutables.value.Value;

import javax.annotation.Nullable;

/**
 * Composer-level command (Bug #82242): whether a programmatic caller is connected to this Composer browser
 * tab through a Composer connection. Drives the toolbar's link icon, which shows the tab's
 * connection state whatever sheet is focused and however many are open.
 *
 * <p>Delivered on {@code /user/composer-client}, like {@link FocusSheetCommand}, to the tab's own
 * socket session.
 */
@Value.Immutable
@JsonSerialize(as = ImmutableComposerAgentActiveCommand.class)
public abstract class ComposerAgentActiveCommand {
   /** Discriminator the browser uses on the shared composer-client topic. */
   public static final String TYPE = "composerAgentActive";

   @Value.Default
   public String type() {
      return TYPE;
   }

   /** Whether a programmatic caller is connected to the tab. */
   public abstract boolean active();

   /** Who the connected caller acts as, for the icon's tooltip; {@code null} when inactive. */
   @Nullable
   public abstract String ownerLabel();

   public static Builder builder() {
      return new Builder();
   }

   public static class Builder extends ImmutableComposerAgentActiveCommand.Builder {
   }
}
