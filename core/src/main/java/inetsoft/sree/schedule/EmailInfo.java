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
package inetsoft.sree.schedule;

import com.fasterxml.jackson.databind.JsonNode;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.sree.internal.HttpXMLSerializable;
import inetsoft.util.PasswordEncryption;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.io.Serializable;

/**
 * EmailInfo stores information related to emailing reports.
 *
 * @version 8.5, 6/26/2006
 * @author InetSoft Technology Corp
 */
class EmailInfo implements Cloneable, Serializable, HttpXMLSerializable {
   /**
    * Create an empty object.
    */
   public EmailInfo() {
   }

   /**
    * Copies the settings. The fields are texts and flags, which the copy may share, except the
    * CSV settings: the copy gets its own {@link CSVConfig} object (a field copy, so setting the
    * delimiter, quote or flags on the copy leaves the original alone). That object's list of
    * tables to export is not copied: it is only ever replaced through its setter, never changed
    * in place, so the copy and the original may share it.
    */
   @Override
   public Object clone() {
      try {
         EmailInfo copy = (EmailInfo) super.clone();
         copy.csvConfig = csvConfig == null ? null : (CSVConfig) csvConfig.clone();
         return copy;
      }
      catch(CloneNotSupportedException e) {
         throw new IllegalStateException(e);
      }
   }

   /**
    * Set the emails to send the report.
    * @param emails comma separated email list.
    */
   public void setEmails(String emails) {
      this.emails = emails;
   }

   /**
    * Get all emails to send the report.
    */
   public String getEmails() {
      return emails;
   }

   /**
    * Set the from text of the email that is sent by this replet action.
    * @param from the from text of the email header.
    */
   public void setFrom(String from) {
      if(from != null && !from.equals("")) {
         this.from = from;
      }
   }

   /**
    * Get the from text of the email header.
    * @return from text of the email header.
    */
   public String getFrom() {
      return from;
   }

   /**
    * Set email message.
    */
   public void setMessage(String msg) {
      this.message = msg;
   }

   /**
    * Get the email text message.
    */
   public String getMessage() {
      return message;
   }

   /**
    * Gets the flag that indicates if the email message body is formatted as
    * HTML.
    *
    * @return <tt>true</tt> if HTML; <tt>false</tt> otherwise.
    */
   public boolean isMessageHtml() {
      return messageHtml;
   }

   /**
    * Sets the flag that indicates if the email message body is formatted as
    * HTML.
    *
    * @param messageHtml <tt>true</tt> if HTML; <tt>false</tt> otherwise.
    */
   public void setMessageHtml(boolean messageHtml) {
      this.messageHtml = messageHtml;
   }

   /**
    * Set email attachment's name.
    */
   public void setAttachmentName(String attachmentName) {
      this.attachmentName = attachmentName;
   }

   /**
    * Get the email attachment's name.
    */
   public String getAttachmentName() {
      return attachmentName;
   }

   /**
    * Set the email subject.
    */
   public void setSubject(String subject) {
      this.subject = subject;
   }

   /**
    * Get the email subject.
    */
   public String getSubject() {
      return subject;
   }

   /**
    * Set the email file format.
    */
   public void setFileFormat(String format) {
      this.format = format;
   }

   /**
    * Get the email file format.
    */
   public String getFileFormat() {
      return format;
   }

   /**
    * Set the csv file configuration.
    */
   public void setCSVConfig(CSVConfig csvConfig) {
      this.csvConfig = csvConfig;
   }

   /**
    * Get the csv file configuration.
    */
   public CSVConfig getCSVConfig() {
      return this.csvConfig;
   }

   /**
    * Write itself to a xml file
    */
   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<MailTo ");

      if(getEmails() != null) {
         writer.print(" email=\"" + Tool.escape(byteEncode(getEmails())) +
                      "\"");
      }

      if(getFrom() != null) {
         writer.print(" from=\"" + Tool.escape(byteEncode(getFrom())) + "\"");
      }

      if(getCCAddresses() != null) {
         writer.print(" ccAddresses=\"" + Tool.escape(byteEncode(getCCAddresses())) + "\"");
      }

      if(getBCCAddresses() != null) {
         writer.print(" bccAddresses=\"" + Tool.escape(byteEncode(getBCCAddresses())) + "\"");
      }

      if(getFileFormat() != null) {
         boolean forceLocal = PasswordEncryption.isEncryptForceLocal();
         writer.print(" format=\"" + byteEncode(getFileFormat()) + "\"");
         writer.print(" compressFile=\"" + isCompressFile() + "\"");
         writer.print(" matched=\"" + isMatchLayout() + "\"");
         writer.print(" expandSelections=\"" + isExpandSelections() + "\"");
         writer.print(" onlyDataComponents=\"" + isOnlyDataComponents() + "\"");
         writer.print(" exportAllTabbedTables=\"" + isExportAllTabbedTables() + "\"");

         // only when on, so an as designed task is stored as it was before the option existed
         if(isLightExport()) {
            writer.print(" lightExport=\"true\"");
         }

         writer.print(" useCredential=\"" + (!forceLocal && isUseCredential()) + "\"");

         if(!Tool.isEmptyString(getSecretId()) || !Tool.isEmptyString(getPassword())) {
            if(isUseCredential()) {
               if(forceLocal) {
                  String decryptedPassword = getDecryptedPassword(getSecretId());
                  String password =
                     decryptedPassword != null ? Tool.encryptPassword(byteEncode(decryptedPassword)) : "";
                  writer.print(" password=\"" + password + "\"");
               }
               else {
                  String secretId = getSecretId() != null ? byteEncode(getSecretId()) : "";
                  writer.print(" secretId=\"" + secretId + "\"");
               }
            }
            else {
               String password =
                  getPassword() != null ? Tool.encryptPassword(byteEncode(getPassword())) : "";
               writer.print(" password=\"" + password + "\"");
            }
         }
      }

      String message = getMessage();

      if(messageHtml || message != null) {
         writer.print(" messageHtml=\"" + Boolean.toString(messageHtml) + "\"");
      }

      String attachmentName = getAttachmentName();
      attachmentName = isEncoding() ? attachmentName :
                                      Tool.escape(attachmentName);

      if(attachmentName != null) {
         writer.print(" attachmentName=\"" + byteEncode(attachmentName) + "\"");
      }

      String subject = getSubject();
      subject = isEncoding() ? subject : Tool.escape(subject);

      if(subject != null) {
         writer.print(" subject=\"" + byteEncode(subject) + "\"");
      }

      writer.println(">");

      if(message != null) {
         // a character XML 1.0 can't carry is encoded and marked so parseXML decodes it.
         // Other text is written as before (Bug #77806)
         boolean ctrl = Tool.hasXMLIllegalChars(message);
         String text = ctrl ? Tool.encodeXMLIllegalChars(message) : message;
         writer.println("<message" + (ctrl ? " " + XML_ILLEGAL_CHARS_ATTR + "=\"true\"" : "") +
                        "><![CDATA[" + Tool.splitCDATAEnd(text) + "]]></message>");
      }

      if(getFileFormat() != null && getFileFormat().equals("CSV") && getCSVConfig() != null) {
         csvConfig.writeXML(writer);
      }

      writer.println("</MailTo>");
   }

   /**
    * Parse the replet action definition from xml.
    */
   @Override
   public void parseXML(Element tag) throws Exception {
      emails = tag.getAttribute("email");
      emails = byteDecode(emails);

      from = tag.getAttribute("from");
      from = byteDecode(from);

      // Bug #79654, the former built-in default is not a configured address; treat it as unset
      // so the sender falls back to mail.from.address
      if(LEGACY_DEFAULT_FROM.equals(from)) {
         from = null;
      }

      format = tag.getAttribute("format");
      format = byteDecode(format);

      ccAddresses = tag.getAttribute("ccAddresses");
      ccAddresses = byteDecode(ccAddresses);

      bccAddresses = tag.getAttribute("bccAddresses");
      bccAddresses = byteDecode(bccAddresses);

      compressFile = "true".equals(tag.getAttribute("compressFile"));
      matched = "true".equals(tag.getAttribute("matched"));
      expandSelections = "true".equals(tag.getAttribute("expandSelections"));
      onlyDataComponents = "true".equals(tag.getAttribute("onlyDataComponents"));
      exportAllTabbedTables = "true".equals(tag.getAttribute("exportAllTabbedTables"));
      lightExport = "true".equals(tag.getAttribute("lightExport"));
      useCredential = "true".equals(tag.getAttribute("useCredential"));

      if(useCredential) {
         secretId = byteDecode(tag.getAttribute("secretId"));
      }
      else {
         password = tag.getAttribute("password");
         password = byteDecode(Tool.decryptPassword(password));
      }

      Element messageNode = Tool.getChildNodeByTagName(tag, "message");

      if(messageNode != null) {
         message = Tool.getValue(messageNode);

         // see writeXML, unmarked text is never decoded
         if("true".equals(Tool.getAttribute(messageNode, XML_ILLEGAL_CHARS_ATTR))) {
            message = Tool.decodeXMLIllegalChars(message);
         }
      }
      else if(tag.hasAttribute("message")) {
         // legacy: message was stored as an XML attribute before being moved to a child element
         message = tag.getAttribute("message");
         message = byteDecode(message);
      }
      else {
         // no message at all: keep it null so writeXML does not add an empty one
         message = null;
      }

      messageHtml = "true".equals(tag.getAttribute("messageHtml"));

      attachmentName = tag.getAttribute("attachmentName");
      attachmentName = byteDecode(attachmentName);

      subject = tag.getAttribute("subject");
      subject = byteDecode(subject);

      Element node = Tool.getChildNodeByTagName(tag, "CSVConfig");

      if(node != null) {
         if(csvConfig == null) {
            csvConfig = new CSVConfig();
         }

         csvConfig.parseXML(node);
      }
   }

   /**
    * Equals method.
    */
   public boolean equals(Object val) {
      if(!(val instanceof EmailInfo)) {
         return false;
      }

      EmailInfo ra = (EmailInfo) val;

      return
         Tool.equals(ra.getFrom(), from) &&
         Tool.equals(ra.getFileFormat(), format) &&
         ra.isCompressFile() == compressFile &&
         ra.isMatchLayout() == matched &&
            ra.isExpandSelections() == expandSelections && 
            ra.isOnlyDataComponents() == onlyDataComponents && 
         ra.isLightExport() == lightExport &&
         ra.isMessageHtml() == messageHtml &&
         Tool.equals(ra.getMessage(), message) &&
         Tool.equals(ra.getAttachmentName(), attachmentName) &&
         Tool.equals(ra.getSubject(), subject) &&
         Tool.equals(ra.getEmails(), emails) &&
         Tool.equals(ra.getPassword(), password);
   }

   /**
    * Encode non-ascii characters to unicode enclosed in '[]'.
    * @param source source string.
    * @return encoded string.
    */
   @Override
   public String byteEncode(String source) {
      return encoding ? Tool.byteEncode2(source) : source;
   }

   /**
    * Convert the encoded string to the original unencoded string.
    * @param encString a string encoded using the byteEncode method.
    * @return original string.
    */
   @Override
   public String byteDecode(String encString) {
      return encoding ? Tool.byteDecode(encString) : encString;
   }

   /**
    * Check if this object should encoded when writing.
    * @return <code>true</code> if should encoded, <code>false</code> otherwise.
    */
   @Override
   public boolean isEncoding() {
      return encoding;
   }

   /**
    * Set encoding flag.
    * @param encoding true to encode.
    */
   @Override
   public void setEncoding(boolean encoding) {
      this.encoding = encoding;
   }

   /**
    * Set the flag indicating whether or not the exported
    * file is to be zipped up before it is delivered.
    */
   public void setCompressFile(boolean compress) {
      this.compressFile = compress;
   }

   /**
    * Check if the exported file needs to be zipped up.
    */
   public boolean isCompressFile() {
      return compressFile;
   }

   /**
    * Set the selection of match layout.
    * @param matched the selection of match layout.
    */
   public void setMatchLayout(boolean matched) {
      this.matched = matched;
   }

   /**
    * If match the layout.
    * @return selection of match layout.
    */
   public boolean isMatchLayout() {
      return matched;
   }

   public void setExpandSelections(boolean expandSelections) {
      this.expandSelections = expandSelections;
   }

   public boolean isExpandSelections() {
      return expandSelections;
   }
   
   public void setOnlyDataComponents(boolean onlyDataComponents) {
      this.onlyDataComponents = onlyDataComponents;
   }

   public boolean isOnlyDataComponents() {
      return onlyDataComponents;
   }

   public boolean isUseCredential() {
      return useCredential;
   }

   public void setUseCredential(boolean useCredential) {
      this.useCredential = useCredential;
   }

   public String getSecretId() {
      return secretId;
   }

   public void setSecretId(String secretId) {
      this.secretId = secretId;
   }

   /**
    * Set the encrypt zip file password.
    * @param password the encrypt file password.
    */
   public void setPassword(String password) {
      this.password = password;
   }

   /**
    * Get the encrypt zip file password.
    * @return the encrypt file password.
    */
   public String getPassword() {
      return password;
   }

   /**
    * Get CC addresses.
    * @return
    */
   public String getCCAddresses() {
      return ccAddresses;
   }

   /**
    * Set CC addresses.
    * @param ccAddresses CC mails list.
    */
   public void setCCAddresses(String ccAddresses) {
      this.ccAddresses = ccAddresses;
   }

   /**
    * Get BCC addresses.
    * @return
    */
   public String getBCCAddresses() {
      return bccAddresses;
   }

   /**
    * Set BCC addresses.
    * @param bccAddresses BCC mails list
    */
   public void setBCCAddresses(String bccAddresses) {
      this.bccAddresses = bccAddresses;
   }

   public boolean isExportAllTabbedTables() {
      return exportAllTabbedTables;
   }

   public void setExportAllTabbedTables(boolean exportAllTabbedTables) {
      this.exportAllTabbedTables = exportAllTabbedTables;
   }

   /**
    * Check if the dark content of the dashboard is exported in light colors.
    */
   public boolean isLightExport() {
      return lightExport;
   }

   /**
    * Set whether the dark content of the dashboard is exported in light colors. Only the
    * formats that support it use it.
    */
   public void setLightExport(boolean lightExport) {
      this.lightExport = lightExport;
   }

   public static String getDecryptedPassword(String secretId) {
      if(Tool.isEmptyString(secretId)) {
         return secretId;
      }

      JsonNode jsonNode = Tool.loadCredentials(secretId);

      if(jsonNode != null) {
         try {
            return jsonNode.get("password").asText();
         }
         catch(Exception e) {
            throw new RuntimeException("Failed to load credential by secret ID '" + secretId + "'");
         }
      }

      return null;
   }

   /**
    * Marks a CDATA value whose XML 1.0 illegal characters were encoded with
    * {@link Tool#encodeXMLIllegalChars}, the same marker UniformSQL uses (Bug #77806).
    */
   private static final String XML_ILLEGAL_CHARS_ATTR = "ctrlEncoded";

   private static final String LEGACY_DEFAULT_FROM = "stylereport@inetsoft.com";

   private String emails = "";
   private String from = null;
   private String ccAddresses;
   private String bccAddresses;
   private String format = "PDF";
   private CSVConfig csvConfig = new CSVConfig();
   private String message = null;
   private boolean messageHtml = false;
   private String attachmentName = null;
   private String subject = null;
   private transient boolean encoding = false;

   // Indicates whether the file is to be zipped up
   // before deliverying it.
   private boolean compressFile = false;
   private boolean useCredential = false;
   private String secretId;
   private String password = null;
   private boolean matched = false;
   private boolean expandSelections = false;
   private boolean onlyDataComponents = false;
   private boolean exportAllTabbedTables = false;
   private boolean lightExport = false;
}
