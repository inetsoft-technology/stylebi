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
package inetsoft.util;

import inetsoft.sree.internal.cluster.TestCertificateAuthority;
import org.junit.jupiter.api.*;

import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: the FIPS twin of the certificate cases in
 * {@code BouncyCastleSSLCertificateHelperTests}.
 */
@Tag("core")
class FipsSSLCertificateHelperTest {
   @BeforeAll
   static void createCertificateAuthority() throws Exception {
      ca = TestCertificateAuthority.create();
   }

   @Test
   void certificateHasTheRequestedValidity() throws Exception {
      Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
      X509Certificate certificate = generate(
         Date.from(now.minusSeconds(60)), Date.from(now.plusSeconds(600)));
      assertEquals(now.minusSeconds(60), certificate.getNotBefore().toInstant());
      assertEquals(now.plusSeconds(600), certificate.getNotAfter().toInstant());
      certificate.verify(ca.getKeyPair().getPublic());
   }

   @Test
   void defaultValidityEndsWithTheIssuer() throws Exception {
      X509Certificate certificate = helper.generateCertificate(
         ca.getCertificate(), ca.getKeyPair().getPrivate(), SUBJECT, new char[0]).certificate();
      assertEquals(ca.getCertificate().getNotAfter(), certificate.getNotAfter());
      assertTrue(certificate.getNotBefore().toInstant().isBefore(Instant.now().minusSeconds(3500)));
   }

   @Test
   void certificateCannotIssueOthersAndHasItsOwnSerialNumber() throws Exception {
      Date now = new Date();
      X509Certificate certificate1 = generate(now, now);
      X509Certificate certificate2 = generate(now, now);
      assertEquals(-1, certificate1.getBasicConstraints());
      assertTrue(certificate1.getCriticalExtensionOIDs().contains("2.5.29.19"));
      assertEquals(1, certificate1.getSerialNumber().signum());
      assertTrue(certificate1.getSerialNumber().bitLength() <= 160);
      assertNotEquals(certificate1.getSerialNumber(), certificate2.getSerialNumber());
   }

   private static X509Certificate generate(Date notBefore, Date notAfter) throws Exception {
      return helper.generateCertificate(
         ca.getCertificate(), ca.getKeyPair().getPrivate(), SUBJECT, notBefore, notAfter)
         .certificate();
   }

   private static final String SUBJECT = "O=Test,CN=127.0.0.1";
   private static final SSLCertificateHelper helper = new FipsSSLCertificateHelper();
   private static TestCertificateAuthority ca;
}
