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
package inetsoft.web.embed;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;

import java.awt.*;
import java.io.IOException;

/**
 * Contains info about the assembly that is embedded as a standalone component
 */
@JsonSerialize(using = EmbedAssemblyInfo.Serializer.class)
@JsonDeserialize(using = EmbedAssemblyInfo.Deserializer.class)
public class EmbedAssemblyInfo {
   public String getAssemblyName() {
      return assemblyName;
   }

   public void setAssemblyName(String assemblyName) {
      this.assemblyName = assemblyName;
   }

   public Dimension getAssemblySize() {
      return assemblySize;
   }

   public void setAssemblySize(Dimension assemblySize) {
      this.assemblySize = assemblySize;
   }

   /**
    * Whether the embedded chart's title bar is hidden in this runtime. Runtime-only: the saved
    * sheet is not changed.
    */
   public boolean isHideChartTitle() {
      return hideChartTitle;
   }

   public void setHideChartTitle(boolean hideChartTitle) {
      this.hideChartTitle = hideChartTitle;
   }

   /**
    * The host page's theme for this runtime, "light" or "dark" (lower case), or null when the
    * host asked for none or asked for something else. Runtime-only: the saved sheet is not changed.
    */
   public String getTheme() {
      return theme;
   }

   public void setTheme(String theme) {
      this.theme = theme;
   }

   private String assemblyName;
   private Dimension assemblySize;
   private boolean hideChartTitle;
   private String theme;

   public static final class Serializer extends StdSerializer<EmbedAssemblyInfo> {
      public Serializer() {
         super(EmbedAssemblyInfo.class);
      }

      @Override
      public void serialize(EmbedAssemblyInfo value, JsonGenerator gen, SerializerProvider provider)
         throws IOException
      {
         gen.writeStartObject();
         gen.writeStringField("assemblyName", value.assemblyName);

         if(value.assemblySize == null) {
            gen.writeNullField("assemblySize");
         }
         else {
            gen.writeObjectFieldStart("assemblySize");
            gen.writeNumberField("width", value.assemblySize.width);
            gen.writeNumberField("height", value.assemblySize.height);
            gen.writeEndObject();
         }

         gen.writeBooleanField("hideChartTitle", value.hideChartTitle);

         if(value.theme != null) {
            gen.writeStringField("theme", value.theme);
         }

         gen.writeEndObject();
      }
   }

   public static final class Deserializer extends StdDeserializer<EmbedAssemblyInfo> {
      public Deserializer() {
         super(EmbedAssemblyInfo.class);
      }

      @Override
      public EmbedAssemblyInfo deserialize(JsonParser p, DeserializationContext ctxt)
         throws IOException, JacksonException
      {
         JsonNode node = p.getCodec().readTree(p);
         EmbedAssemblyInfo assemblyInfo = new EmbedAssemblyInfo();
         assemblyInfo.assemblyName = node.get("assemblyName").asText();
         JsonNode child = node.get("assemblySize");

         if(!child.isNull()) {
            int width = child.get("width").asInt();
            int height = child.get("height").asInt();
            assemblyInfo.assemblySize = new Dimension(width, height);
         }

         JsonNode hide = node.get("hideChartTitle");
         assemblyInfo.hideChartTitle = hide != null && hide.asBoolean(false);
         JsonNode theme = node.get("theme");
         assemblyInfo.theme = theme == null || theme.isNull() ? null : theme.asText();
         return assemblyInfo;
      }
   }
}
