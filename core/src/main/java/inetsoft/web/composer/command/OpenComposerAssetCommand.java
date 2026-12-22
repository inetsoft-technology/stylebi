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
package inetsoft.web.composer.command;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.web.viewsheet.AllowNulls;
import org.immutables.value.Value;

import javax.annotation.Nullable;
import java.util.Map;

@Value.Immutable
@Value.Style(jdkOnly = true)
@JsonSerialize(as = ImmutableOpenComposerAssetCommand.class)
public abstract class OpenComposerAssetCommand {
   @Nullable
   public abstract String assetId();

   @Nullable
   public abstract String folderId();

   @Nullable
   public abstract String baseDataSource();

   public abstract boolean viewsheet();

   @Value.Default
   public boolean wsWizard() {
      return false;
   }

   @Nullable
   public abstract String parentId();

   @Value.Default
   public int baseDataSourceType() {
      return -1;
   }

   /**
    * The server-opened runtime id to attach to, or {@code null} for the normal flow where the
    * browser opens its own runtime. Set when a programmatic tool (e.g. {@code open_base_worksheet})
    * already opened the runtime server-side -- the browser must attach to that runtime instead
    * of opening a second one of the same asset.
    */
   @Nullable
   public abstract String runtimeId();

   /**
    * The properties of an extension that sends this command, written as extra top-level
    * properties of the command. A value may be null.
    */
   @JsonAnyGetter
   @AllowNulls
   public abstract Map<String, Object> extensionProperties();

   /**
    * Whether the runtime named by {@link #runtimeId()} was created solely for the tab this command
    * opens (a programmatic caller's create_viewsheet/create_worksheet), so closing the tab must also close the
    * runtime on the server. False for a runtime other things depend on (open_base_worksheet, whose
    * worksheet is linked to the viewsheet's sandbox), which the tab must not dispose.
    *
    * <p>The browser's default is "a tab opened with a server-provided runtime id does not own it",
    * so without this flag closing a tab created by a programmatic caller never sent the server close event and the
    * runtime, and the programmatic session attached to it, stayed alive and editable.
    */
   @Value.Default
   public boolean closeRuntimeOnTabClose() {
      return false;
   }

   public static Builder builder() {
      return new Builder();
   }

   public static class Builder extends ImmutableOpenComposerAssetCommand.Builder {
   }
}
