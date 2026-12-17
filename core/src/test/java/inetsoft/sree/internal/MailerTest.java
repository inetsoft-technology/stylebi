/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.sree.internal;

import inetsoft.sree.SreeEnv;
import inetsoft.uql.tabular.oauth.AuthorizationClient;
import inetsoft.uql.tabular.oauth.Tokens;
import inetsoft.util.DataSpace;
import inetsoft.web.admin.general.model.model.SMTPAuthType;
import jakarta.mail.*;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("core")
class MailerTest {
   private MockedStatic<SreeEnv> sreeEnvStatic;
   private MockedStatic<AuthorizationClient> authorizationClientStatic;
   private MockedStatic<DataSpace> dataSpaceStatic;

   @BeforeEach
   void setUp() throws Exception {
      sreeEnvStatic = mockStatic(SreeEnv.class, withSettings().lenient());
      authorizationClientStatic =
         mockStatic(AuthorizationClient.class, withSettings().lenient());

      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.auth")).thenReturn("none");
      DataSpace dataSpace = mock(DataSpace.class);
      dataSpaceStatic = mockStatic(DataSpace.class, withSettings().lenient());
      dataSpaceStatic.when(DataSpace::getDataSpace).thenReturn(dataSpace);

      // no unexpired access token, so the token is always refreshed
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.tokenExpiration")).thenReturn(null);
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.tokenUri"))
         .thenReturn("https://example.com/token");
      sreeEnvStatic.when(() -> SreeEnv.getPassword("mail.smtp.refreshToken"))
         .thenReturn("refresh-token");

      authorizationClientStatic
         .when(() -> AuthorizationClient.refresh(
            any(), any(), any(), any(), any(), anySet(), anyBoolean(), any()))
         .thenReturn(Tokens.builder()
                        .accessToken("access-token")
                        .refreshToken("refresh-token")
                        .issued(0L)
                        .expiration(0L)
                        .build());
   }

   @AfterEach
   void tearDown() {
      dataSpaceStatic.close();
      authorizationClientStatic.close();
      sreeEnvStatic.close();
   }

   // a silent SMTP server must not block the send forever (#81911)
   @Test
   void smtpSessionHasDefaultTimeouts() {
      java.util.Properties prop = new java.util.Properties();
      Mailer.applyTimeouts(prop, "smtp");

      assertEquals("30000", prop.getProperty("mail.smtp.connectiontimeout"));
      assertEquals("60000", prop.getProperty("mail.smtp.timeout"));
      assertEquals("60000", prop.getProperty("mail.smtp.writetimeout"));
   }

   @Test
   void smtpTimeoutsHonorConfiguredValuesAndIgnoreInvalid() {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.connectiontimeout"))
         .thenReturn("5000");
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.timeout")).thenReturn("abc");
      java.util.Properties prop = new java.util.Properties();
      Mailer.applyTimeouts(prop, "smtps");

      assertEquals("5000", prop.getProperty("mail.smtps.connectiontimeout"));
      assertEquals("60000", prop.getProperty("mail.smtps.timeout"));
   }

   // the flags configured in the EM must be applied when the access token is refreshed
   @Test
   void refreshAppliesConfiguredOAuthFlags() {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.oauthFlags"))
         .thenReturn("flag1 flag2");

      Mailer.getAccessToken(SMTPAuthType.SASL_XOAUTH2);

      assertEquals(Set.of("flag1", "flag2"), captureFlags());
   }

   // deployments that set the misspelled property directly must keep working
   @Test
   void refreshFallsBackToLegacyOAuthFlagsProperty() {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.outhFlags")).thenReturn("legacyFlag");

      Mailer.getAccessToken(SMTPAuthType.SASL_XOAUTH2);

      assertEquals(Set.of("legacyFlag"), captureFlags());
   }

   @Test
   void refreshSendsNoFlagsWhenNotConfigured() {
      Mailer.getAccessToken(SMTPAuthType.SASL_XOAUTH2);

      assertEquals(Set.of(), captureFlags());
   }

   // a blank value must not turn into a single empty flag
   @Test
   void refreshSendsNoFlagsWhenOAuthFlagsAreBlank() {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.oauthFlags")).thenReturn("   ");

      Mailer.getAccessToken(SMTPAuthType.SASL_XOAUTH2);

      assertEquals(Set.of(), captureFlags());
   }

   // extra whitespace must not turn into empty flags
   @Test
   void refreshIgnoresExtraWhitespaceInOAuthFlags() {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.oauthFlags"))
         .thenReturn("  flag1   flag2  ");

      Mailer.getAccessToken(SMTPAuthType.SASL_XOAUTH2);

      assertEquals(Set.of("flag1", "flag2"), captureFlags());
   }

   // the flags are only configurable for SASL XOAUTH2. flags left over from a previous SASL
   // XOAUTH2 configuration must not change the google token refresh.
   @Test
   void refreshSendsNoFlagsForGoogleAuth() {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("mail.smtp.oauthFlags"))
         .thenReturn("flag1 flag2");

      Mailer.getAccessToken(SMTPAuthType.GOOGLE_AUTH);

      assertEquals(Set.of(), captureFlags());
   }

   // Bug #84304: the inline chart is a cid: reference to the embedded part, not a bare file name
   @Test
   void dataUriImageBecomesInlineCidPartWithPlainTextBulletsAndFirstAttachment(@TempDir Path dir)
      throws Exception
   {
      Path report = dir.resolve("report.pdf");
      Files.write(report, new byte[]{ 1, 2, 3, 4 });
      String html = "<p>Please review</p><img src=\"data:image/png;base64," +
         Base64.getEncoder().encodeToString(PNG) + "\">" +
         "<p>Sales rose 5% &amp; margin &lt; 3%. 中文 😀</p>" +
         "<ul><li>Bullet one</li><li>R&amp;D second</li></ul>";

      MimeMessage msg = send(html, new File[]{ report.toFile() }, null, false, true);
      List<Part> parts = leaves(msg);

      Part image = single(parts, p -> p.isMimeType("image/png"));
      String cid = ((MimeBodyPart) image).getContentID();
      assertNotNull(cid);
      String name = cid.substring(1, cid.length() - 1);
      assertEquals(Part.INLINE, image.getDisposition());
      assertArrayEquals(PNG, bytes(image));

      String htmlPart = (String) single(parts, p -> p.isMimeType("text/html")).getContent();
      assertTrue(htmlPart.contains("src=\"cid:" + name + "\""), htmlPart);
      assertFalse(htmlPart.contains("data:image"), htmlPart);

      String text = plainText(parts);
      assertTrue(text.contains("Sales rose 5% & margin < 3%. 中文 😀"), text);
      assertTrue(text.contains("\n- Bullet one\n- R&D second"), text);
      assertFalse(text.contains("&amp;"), text);

      Part attachment = single(parts, p -> Part.ATTACHMENT.equals(dispositionOf(p)));
      assertEquals("report.pdf", attachment.getFileName());
      assertArrayEquals(new byte[]{ 1, 2, 3, 4 }, bytes(attachment));
   }

   // every attachment is a real attachment when the body is not an mhtml file (index 0 included)
   @Test
   void everyAttachmentIsAttachedWhenTheBodyIsNotAnMhtmlFile(@TempDir Path dir) throws Exception {
      Path first = dir.resolve("a.pdf");
      Path second = dir.resolve("b.txt");
      Files.write(first, new byte[]{ 7 });
      Files.write(second, new byte[]{ 8 });

      MimeMessage msg = send("<p>x</p>", new File[]{ first.toFile(), second.toFile() }, null,
                             false, true);
      Set<String> names = new TreeSet<>();

      for(Part p : leaves(msg)) {
         if(Part.ATTACHMENT.equals(dispositionOf(p))) {
            names.add(p.getFileName());
         }
      }

      assertEquals(Set.of("a.pdf", "b.txt"), names);
   }

   // the plain part is the text a person reads: entities decoded, <br> and <p> break lines
   @Test
   void plainTextPartDecodesEntitiesAndBreaksLines() throws Exception {
      MimeMessage msg = send("<p>a &amp; b</p><p>5 &lt; 6<br>next&nbsp;line</p>", null, null,
                             false, true);

      String text = plainText(leaves(msg));

      assertEquals("\n\na & b\n\n5 < 6\nnext line", text);
   }

   // a message without any HTML keeps the plain-text path untouched
   @Test
   void plainBodyIsSentAsTextOnly() throws Exception {
      MimeMessage msg = send("just text & more", null, null, false, false);

      List<Part> parts = leaves(msg);

      assertEquals(1, parts.size());
      assertEquals("just text & more", ((String) parts.get(0).getContent()).trim());
      assertTrue(parts.get(0).isMimeType("text/plain"), parts.get(0).getContentType());
   }

   // the mhtml path embeds data-uri images with the same cid: reference
   @Test
   void mhtmlBodyFileDataUriImageIsReferencedByCid(@TempDir Path dir) throws Exception {
      Path body = dir.resolve("body.html");
      Path extra = dir.resolve("extra.pdf");
      Files.write(body, ("<html><body><img src=\"data:image/png;base64," +
         Base64.getEncoder().encodeToString(PNG) + "\"></body></html>")
                     .getBytes(StandardCharsets.UTF_8));
      Files.write(extra, new byte[]{ 9 });

      MimeMessage msg = send("hello", new File[]{ body.toFile(), extra.toFile() }, List.of(),
                             true, false);
      List<Part> parts = leaves(msg);
      String cid = ((MimeBodyPart) single(parts, p -> p.isMimeType("image/png"))).getContentID();
      String name = cid.substring(1, cid.length() - 1);
      String htmlPart = (String) single(parts, p -> p.isMimeType("text/html")).getContent();

      assertTrue(htmlPart.contains("src=\"cid:" + name + "\""), htmlPart);
      List<String> attached = new ArrayList<>();

      for(Part p : parts) {
         if(Part.ATTACHMENT.equals(dispositionOf(p))) {
            attached.add(p.getFileName());
         }
      }

      assertEquals(List.of("extra.pdf"), attached);
   }

   private MimeMessage send(String body, File[] attach, Collection<?> images, boolean mhtml,
                            boolean htmlContent) throws Exception
   {
      Properties props = new Properties();
      props.setProperty("mail.smtp.host", "stub.invalid");
      Session session = Session.getInstance(props);
      session.setProvider(new Provider(Provider.Type.TRANSPORT, "smtp",
                                       CapturingTransport.class.getName(), "test", "1"));
      CapturingTransport.sent = null;
      new Mailer().send(session, "to@example.com", null, null, "from@example.com", "Subject",
                        body, attach, images, mhtml, htmlContent);
      assertNotNull(CapturingTransport.sent, "nothing was handed to the transport");
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      CapturingTransport.sent.writeTo(out);
      return new MimeMessage(session, new ByteArrayInputStream(out.toByteArray()));
   }

   private static List<Part> leaves(Part part) throws Exception {
      List<Part> result = new ArrayList<>();

      if(part.isMimeType("multipart/*")) {
         Multipart mp = (Multipart) part.getContent();

         for(int i = 0; i < mp.getCount(); i++) {
            result.addAll(leaves(mp.getBodyPart(i)));
         }
      }
      else {
         result.add(part);
      }

      return result;
   }

   private static Part single(List<Part> parts, ThrowingPredicate filter) throws Exception {
      List<Part> found = new ArrayList<>();

      for(Part p : parts) {
         if(filter.test(p)) {
            found.add(p);
         }
      }

      assertEquals(1, found.size(), "expected exactly one matching part");
      return found.get(0);
   }

   // the wire form uses CRLF line ends; compare with LF
   private static String plainText(List<Part> parts) throws Exception {
      return ((String) single(parts, p -> p.isMimeType("text/plain")).getContent())
         .replace("\r\n", "\n");
   }

   private static String dispositionOf(Part p) throws Exception {
      return p.getDisposition();
   }

   private static byte[] bytes(Part p) throws Exception {
      try(InputStream in = p.getInputStream()) {
         return in.readAllBytes();
      }
   }

   private interface ThrowingPredicate {
      boolean test(Part p) throws Exception;
   }

   /** Stands in for the SMTP transport: keeps the message instead of connecting anywhere. */
   public static class CapturingTransport extends Transport {
      static volatile MimeMessage sent;

      public CapturingTransport(Session session, URLName urlname) {
         super(session, urlname);
      }

      @Override
      protected boolean protocolConnect(String host, int port, String user, String password) {
         return true;
      }

      @Override
      public void sendMessage(Message message, Address[] addresses) throws MessagingException {
         ((MimeMessage) message).saveChanges();
         sent = (MimeMessage) message;
      }
   }

   private static final byte[] PNG = {
      (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'
   };

   @SuppressWarnings("unchecked")
   private Set<String> captureFlags() {
      ArgumentCaptor<Set<String>> captor = ArgumentCaptor.forClass(Set.class);
      authorizationClientStatic.verify(() -> AuthorizationClient.refresh(
         any(), any(), any(), any(), any(), captor.capture(), anyBoolean(), any()));
      return captor.getValue();
   }
}
