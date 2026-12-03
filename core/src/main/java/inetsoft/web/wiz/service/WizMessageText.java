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

/**
 * Turns the plain-text message of a wiz delivery request into the HTML the native mail chain
 * expects (Redmine #82498). The Viewer's Email and Share dialogs edit the message with an HTML
 * editor, so {@code VSEmailService} and {@code ShareController} hand it to the mailer as HTML; a
 * plain-text caller must therefore be escaped, or markup-like text is delivered as markup and only
 * a bare {@code &} survives as an entity.
 */
public final class WizMessageText {
   private WizMessageText() {
   }

   /**
    * Escapes {@code & < > " '} and replaces each line break (CRLF, CR or LF) by {@code <br>}.
    * The text is not wrapped in a paragraph; a null message is empty. Call it once per request,
    * on the way into an HTML sink, and never on text bound for Slack or Google Chat.
    */
   public static String toHtml(String text) {
      if(text == null || text.isEmpty()) {
         return "";
      }

      StringBuilder html = new StringBuilder(text.length() + 16);

      for(int i = 0; i < text.length(); i++) {
         char c = text.charAt(i);

         switch(c) {
         case '&':
            html.append("&amp;");
            break;
         case '<':
            html.append("&lt;");
            break;
         case '>':
            html.append("&gt;");
            break;
         case '"':
            html.append("&quot;");
            break;
         case '\'':
            html.append("&#39;");
            break;
         case '\r':
            html.append("<br>");

            if(i + 1 < text.length() && text.charAt(i + 1) == '\n') {
               i++;
            }

            break;
         case '\n':
            html.append("<br>");
            break;
         default:
            html.append(c);
         }
      }

      return html.toString();
   }

   /**
    * The inverse of {@link #toHtml}, for showing a stored action message back to a plain-text
    * caller: reverses exactly the entities {@code toHtml} writes ({@code &amp; &lt; &gt; &quot;
    * &#39;}) and turns {@code <br>} into a line feed, in one left-to-right pass so a decoded
    * character is never decoded again. Any other markup (a message the portal editor wrote as
    * rich text) is left as it is. A null message is empty.
    */
   public static String toPlain(String html) {
      if(html == null || html.isEmpty()) {
         return "";
      }

      StringBuilder text = new StringBuilder(html.length());
      int i = 0;

      while(i < html.length()) {
         if(html.startsWith("<br>", i)) {
            text.append('\n');
            i += 4;
         }
         else if(html.startsWith("&amp;", i)) {
            text.append('&');
            i += 5;
         }
         else if(html.startsWith("&lt;", i)) {
            text.append('<');
            i += 4;
         }
         else if(html.startsWith("&gt;", i)) {
            text.append('>');
            i += 4;
         }
         else if(html.startsWith("&quot;", i)) {
            text.append('"');
            i += 6;
         }
         else if(html.startsWith("&#39;", i)) {
            text.append('\'');
            i += 5;
         }
         else {
            text.append(html.charAt(i++));
         }
      }

      return text.toString();
   }

   /**
    * The message of a stored action as the plugin's plain-text field shows it: decoded when the
    * action sends it as HTML, as stored otherwise.
    */
   public static String ofStored(String stored, boolean html) {
      return html ? toPlain(stored) : (stored == null ? "" : stored);
   }
}
