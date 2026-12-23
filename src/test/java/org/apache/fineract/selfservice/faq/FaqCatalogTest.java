/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.faq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.apache.fineract.selfservice.faq.data.FaqItemData;
import org.apache.fineract.selfservice.faq.service.FaqCatalog;
import org.apache.fineract.selfservice.faq.service.FaqCatalog.Entry;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

class FaqCatalogTest {

  private static final String SEED =
      "/db/changelog/tenant/module/selfservice/parts/104-add-faq-mobile.xml";

  private static Entry e(final String name, final String text) {
    return new Entry(name, text);
  }

  @Test
  void pairsQuestionsAndAnswersOfTheChannelInNumericOrder() {
    final List<FaqItemData> items =
        FaqCatalog.build(
            List.of(
                e("SELF_SERVICE_MOBILE_FAQ_QUESTION_10", "Q10"),
                e("SELF_SERVICE_MOBILE_FAQ_RESPONSE_10", "A10"),
                e("SELF_SERVICE_MOBILE_FAQ_QUESTION_2", "Q2"),
                e("SELF_SERVICE_MOBILE_FAQ_RESPONSE_2", "A2"),
                e("SELF_SERVICE_WEB_FAQ_QUESTION_1", "web"),
                e("SELF_SERVICE_WEB_FAQ_RESPONSE_1", "web"),
                e("SELF_SERVICE_LOGIN_SMS", "not a question")),
            "MOBILE",
            null);
    assertEquals(2, items.size());
    assertEquals("MOBILE_2", items.get(0).getKey());
    assertEquals(2, items.get(0).getNumber());
    assertEquals("Q2", items.get(0).getQuestion());
    assertEquals("A2", items.get(0).getAnswer());
    assertEquals("MOBILE_10", items.get(1).getKey());
  }

  @Test
  void hidesIncompleteOrEmptiedPairs() {
    final List<FaqItemData> items =
        FaqCatalog.build(
            List.of(
                e("SELF_SERVICE_MOBILE_FAQ_QUESTION_1", "Only a question"),
                e("SELF_SERVICE_MOBILE_FAQ_QUESTION_2", "Retired"),
                e("SELF_SERVICE_MOBILE_FAQ_RESPONSE_2", "   "),
                e("SELF_SERVICE_MOBILE_FAQ_RESPONSE_3", "Only an answer")),
            "MOBILE",
            "ES");
    assertTrue(items.isEmpty());
  }

  @Test
  void prefersTheLanguageVariantAndFallsBackPerText() {
    final List<Entry> templates =
        List.of(
            e("SELF_SERVICE_MOBILE_FAQ_QUESTION_1", "¿Hola?"),
            e("SELF_SERVICE_MOBILE_FAQ_RESPONSE_1", "Sí"),
            e("SELF_SERVICE_MOBILE_FAQ_QUESTION_1_EN", "Hello?"));
    final FaqItemData en = FaqCatalog.build(templates, "MOBILE", "EN").get(0);
    assertEquals("Hello?", en.getQuestion());
    assertEquals("Sí", en.getAnswer());
    final FaqItemData es = FaqCatalog.build(templates, "MOBILE", "ES").get(0);
    assertEquals("¿Hola?", es.getQuestion());
  }

  @Test
  void languageOfLocale() {
    assertEquals("ES", FaqCatalog.language("es_MX"));
    assertEquals("EN", FaqCatalog.language("en-US"));
    assertEquals("EN", FaqCatalog.language(" en "));
    assertNull(FaqCatalog.language(""));
    assertNull(FaqCatalog.language(null));
    assertNull(FaqCatalog.language("spanish"));
    assertNull(FaqCatalog.language("-"));
    assertNull(FaqCatalog.language("_"));
  }

  @Test
  void answersKeepLineBreaksWithoutTrailingSpaces() {
    final FaqItemData item =
        FaqCatalog.build(
                List.of(
                    e("SELF_SERVICE_MOBILE_FAQ_QUESTION_1", " Q "),
                    e("SELF_SERVICE_MOBILE_FAQ_RESPONSE_1", "\r\nLine 1  \r\n• item\n\n")),
                "MOBILE",
                null)
            .get(0);
    assertEquals("Q", item.getQuestion());
    assertEquals("Line 1\n• item", item.getAnswer());
  }

  /** The Liquibase seed publishes five complete Spanish and English questions. */
  @Test
  void seedPublishesFiveQuestionsInBothLanguages() throws Exception {
    final List<Entry> entries = new ArrayList<>();
    try (InputStream in = FaqCatalogTest.class.getResourceAsStream(SEED)) {
      final Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
      final NodeList inserts = doc.getElementsByTagName("insert");
      for (int i = 0; i < inserts.getLength(); i++) {
        String name = null;
        String text = null;
        final NodeList columns = ((Element) inserts.item(i)).getElementsByTagName("column");
        for (int c = 0; c < columns.getLength(); c++) {
          final Element column = (Element) columns.item(c);
          if ("name".equals(column.getAttribute("name"))) {
            name = column.getAttribute("value");
          } else if ("text".equals(column.getAttribute("name"))) {
            text = column.getAttribute("value");
          }
        }
        entries.add(e(name, text));
      }
    }
    assertEquals(20, entries.size());
    final List<FaqItemData> es = FaqCatalog.build(entries, "MOBILE", "ES");
    final List<FaqItemData> en = FaqCatalog.build(entries, "MOBILE", "EN");
    assertEquals(5, es.size());
    assertEquals(5, en.size());
    assertEquals("¿Cómo descargo y empiezo a usar Banca Móvil?", es.get(0).getQuestion());
    assertTrue(es.get(1).getAnswer().contains("\n• Código QR\n"));
    assertTrue(en.get(0).getQuestion().startsWith("How do I download"));
  }
}
