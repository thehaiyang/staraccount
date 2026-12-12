package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarrierTest {
  @Test fun foreignNumbersNeverHitTheMainlandTable() {
    assertEquals("+1", carrier("+1 310 555 1234"))
    assertEquals("+1", carrier("+13105551234"))
    assertEquals("+1", carrier("001 310 555 1234"))
    assertEquals("+44", carrier("+44 7700 900123"))
    assertEquals("+852", carrier("+852 9123 4567"))
    assertEquals("+7", carrier("+7 912 345 6789"))
  }

  @Test fun mainlandNumbersStillResolve() {
    assertEquals("中国联通", carrier("13105551234"))
    assertEquals("中国移动", carrier("+86 138 0000 1234"))
    assertEquals("中国移动", carrier("0086 138 0000 1234"))
    assertEquals("中国移动", carrier("86 138 0000 1234"))
    assertEquals("中国电信", carrier("133 0000 0000"))
    assertEquals("中国广电", carrier("+86 192 0000 0000"))
    assertEquals("", carrier("+86 12"))
    assertEquals("", carrier(""))
  }

  @Test fun manualCarrierRoundTripsAndWins() {
    val d = AtlasData(identities = listOf(
      Identity("p1", "phone", "+86 138 0000 1234", carrierName = "中国联通"),
      Identity("p2", "phone", "+86 138 0000 5678"),
    ))
    val text = encodeAtlas(d)
    assertTrue(text, text.contains("\"carrier\":\"中国联通\""))
    assertEquals(1, Regex("\"carrier\"").findAll(text).count())
    val back = decodeAtlas(text)
    assertEquals("中国联通", back.identities[0].carrierShown)
    assertEquals("中国移动", back.identities[1].carrierShown)
    assertNull(back.identities[1].carrierName)
    assertEquals(Merge.sig(d), Merge.sig(back))
    val blank = decodeAtlas("""{"identities":[{"id":"a","type":"phone","value":"+1 310 555 1234","carrier":"  "}],"accounts":[],"deleted":{}}""")
    assertNull(blank.identities[0].carrierName)
    assertEquals("+1", blank.identities[0].carrierShown)
    assertFalse(encodeAtlas(blank).contains("carrier"))
  }
}
