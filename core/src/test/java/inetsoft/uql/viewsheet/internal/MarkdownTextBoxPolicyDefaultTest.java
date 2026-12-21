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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Without a policy bean, {@link MarkdownTextBoxPolicy#get()} returns the community default, for
 * which no text box is a markdown text box, so every text box is converted as plain text.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MarkdownTextBoxPolicyDefaultTest {
   @Test
   void getReturnsTheDefaultPolicyWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultMarkdownTextBoxPolicy.class, MarkdownTextBoxPolicy.get());
   }

   @Test
   void noTextBoxIsAMarkdownTextBox() {
      MarkdownTextBoxPolicy policy = MarkdownTextBoxPolicy.get();

      for(String name : new String[] { "TextBox1", "Text1", "markdown1", "Markdown", "", null }) {
         assertFalse(policy.isMarkdownTextBox(name), String.valueOf(name));
      }
   }
}
