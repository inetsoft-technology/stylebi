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
package inetsoft.web.wiz.service;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Redmine #82498: a plain-text delivery message becomes the HTML the mail chain expects. */
@Tag("core")
class WizMessageTextTest {
   @Test
   void nullAndEmptyAreEmpty() {
      assertEquals("", WizMessageText.toHtml(null));
      assertEquals("", WizMessageText.toHtml(""));
   }

   @Test
   void blankTextIsKeptAsIs() {
      assertEquals("   ", WizMessageText.toHtml("   "));
   }

   @Test
   void everyLineBreakStyleBecomesOneBr() {
      assertEquals("a<br>b", WizMessageText.toHtml("a\r\nb"));
      assertEquals("a<br>b", WizMessageText.toHtml("a\rb"));
      assertEquals("a<br>b", WizMessageText.toHtml("a\nb"));
      assertEquals("a<br><br>b", WizMessageText.toHtml("a\n\nb"));
   }

   @Test
   void allFiveSpecialCharactersAreEscaped() {
      assertEquals("5 &lt; 6 &amp; R&amp;D", WizMessageText.toHtml("5 < 6 & R&D"));
      assertEquals("&lt;a href=&quot;x&quot;&gt;it&#39;s&lt;/a&gt;",
                   WizMessageText.toHtml("<a href=\"x\">it's</a>"));
   }

   @Test
   void textThatLooksLikeHtmlOrAnEntityIsEscapedExactlyOnce() {
      assertEquals("&lt;p&gt;x&lt;/p&gt;", WizMessageText.toHtml("<p>x</p>"));
      assertEquals("&amp;lt;", WizMessageText.toHtml("&lt;"));
   }

   @Test
   void theMailerBodyIsWhatTheViewerWouldSend() {
      // the mailer re-serializes the body with Jsoup, as Mailer.extractImages does
      String body = Jsoup.parse(WizMessageText.toHtml("R&D <b>bold</b> 5 < 6")).body().html();

      assertEquals("R&amp;D &lt;b&gt;bold&lt;/b&gt; 5 &lt; 6", body);
   }

   @Test
   void toPlainReversesExactlyWhatToHtmlWrites() {
      String[] texts = { "a", "5 < 6 & R&D", "<a href=\"x\">it's</a>", "&lt;", "&amp;lt;",
                         "a\nb\n\nc", "<br>", "lone <", "&#39;&quot;" };

      for(String text : texts) {
         assertEquals(text, WizMessageText.toPlain(WizMessageText.toHtml(text)), text);
      }
   }

   @Test
   void toPlainDecodesOnceAndLeavesOtherMarkupAlone() {
      assertEquals("", WizMessageText.toPlain(null));
      assertEquals("&lt;", WizMessageText.toPlain("&amp;lt;"));
      assertEquals("<p>x</p>", WizMessageText.toPlain("<p>x</p>"));
      assertEquals("&nbsp;&copy;", WizMessageText.toPlain("&nbsp;&copy;"));
      assertEquals("a\nb", WizMessageText.toPlain("a<br>b"));
   }

   @Test
   void ofStoredDecodesOnlyAnHtmlMessage() {
      assertEquals("a < b", WizMessageText.ofStored("a &lt; b", true));
      assertEquals("a &lt; b", WizMessageText.ofStored("a &lt; b", false));
      assertEquals("", WizMessageText.ofStored(null, false));
   }

   @Test
   void theTextPartOfTheMessageStaysThePlainText() {
      // the mailer derives the text/plain alternative from the HTML body (Mailer.getPlainText is
      // private); a Jsoup text() read stands in for it
      String raw = "R&D <b>bold</b> 5 < 6 \"q\" it's";
      String text = Jsoup.parse(WizMessageText.toHtml(raw)).body().text();

      assertEquals(raw, text);
   }
}
