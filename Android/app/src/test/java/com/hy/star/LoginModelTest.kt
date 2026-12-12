package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginModelTest {
  @Test fun providerAndViaRoundTrip() {
    val d = AtlasData(
      identities = listOf(
        Identity("p1", "phone", "+86 138 0000 1234"),
        Identity("w1", "login", "atlas_wx", color = "#07c160", provider = "wechat", via = "p1"),
        Identity("a1", "login", "me@icloud.com", color = "#1d1d1f", provider = "apple"),
      ),
      accounts = listOf(Account("x", "美团", "meituan.com", "出行", listOf("w1"), createdAt = 1.0)),
    )
    val text = encodeAtlas(d)
    assertTrue(text, text.contains("\"provider\":\"wechat\""))
    assertTrue(text, text.contains("\"via\":\"p1\""))
    assertEquals(1, Regex("\"via\"").findAll(text).count())          // omitted when empty
    assertEquals(2, Regex("\"provider\"").findAll(text).count())     // omitted on email / phone
    val back = decodeAtlas(text)
    assertEquals("wechat", back.identities[1].provider)
    assertEquals("p1", back.identities[1].via)
    assertTrue(back.identities[1].isWechat)
    assertTrue(back.identities[2].isApple)
    assertNull(back.identities[2].via)
    assertNull(back.identities[0].provider)
    assertEquals(listOf("w1"), back.accounts[0].identityIds)
    assertEquals(Merge.sig(d), Merge.sig(back))
  }

  @Test fun emptyViaAndProviderAreDropped() {
    val d = decodeAtlas("""{"identities":[{"id":"w","type":"login","value":"x","provider":"wechat","via":""},{"id":"e","type":"email","value":"a@b.c","provider":""}],"accounts":[],"deleted":{}}""")
    assertNull(d.identities[0].via)
    assertNull(d.identities[1].provider)
    val text = encodeAtlas(d)
    assertFalse(text, text.contains("\"via\""))
    assertEquals(1, Regex("\"provider\"").findAll(text).count())
  }

  @Test fun oldBackupLoadsUnchanged() {
    val d = decodeAtlas("""{"identities":[{"id":"a","type":"email","value":"a@b.c"},{"id":"b","type":"phone","value":"1"}],"accounts":[],"deleted":{}}""")
    assertFalse(d.identities.any { it.isLogin })
    val text = encodeAtlas(d)
    assertFalse(text.contains("provider")); assertFalse(text.contains("via"))
  }

  @Test fun validation() {
    assertTrue(validLogin("wechat", "a"))
    assertFalse(validLogin("wechat", "  "))
    assertTrue(validLogin("apple", "me@icloud.com"))
    assertTrue(validLogin("apple", "+86 138 0000 1234"))
    assertFalse(validLogin("apple", "1234"))
    assertFalse(validLogin("apple", "me@icloud"))
    assertFalse(validLogin("apple", "hello"))
  }

  @Test fun pre24AppleCardStillReadsAndIsConverted() {
    // older clients wrote Apple ID as a login card: 2.4 reads it and turns it into a flagged email in place
    val d = decodeAtlas("""{"identities":[{"id":"a1","type":"login","value":"me@icloud.com","provider":"apple","color":"#1d1d1f"}],"accounts":[{"id":"x","name":"Notion","identityIds":["a1"]}],"deleted":{}}""")
    assertTrue(d.identities[0].isApple)
    val m = Migrate24.autoFix(d)
    assertEquals("email", m.identities[0].type); assertTrue(m.identities[0].isAppleID)
    assertEquals(listOf("a1"), m.accounts[0].identityIds)
  }

  @Test fun kindsOrder() {
    assertEquals(listOf("email", "phone", "login"), KINDS)
    assertTrue(kindRank("login") > kindRank("phone"))
    assertEquals("#07c160", providerColor("wechat")); assertEquals("#1d1d1f", providerColor("apple"))
  }

  @Test fun qqLoginCards() {
    val q = Identity("q1", "login", "10001", color = "#12b7f5", provider = "qq")
    assertTrue(q.isQQ); assertFalse(q.isWechat); assertFalse(q.isApple)
    assertEquals("QQ", providerName("qq"))
    assertEquals("#12b7f5", providerColor("qq"))
    assertTrue(validLogin("qq", "12345678"))
    assertTrue(validLogin("qq", "me@qq.com"))
    assertFalse(validLogin("qq", "1234"))
    assertFalse(validLogin("qq", "abcdefg"))
    assertEquals("qq", decodeAtlas(encodeAtlas(AtlasData(identities = listOf(q)))).identities[0].provider)
  }

  @Test fun facebookLoginCards() {
    val f = Identity("f1", "login", "zuck.atlas", color = "#1877f2", provider = "facebook")
    assertTrue(f.isFacebook); assertFalse(f.isWechat); assertFalse(f.isQQ); assertFalse(f.isApple)
    assertEquals("Facebook", providerName("facebook"))
    assertEquals("#1877f2", providerColor("facebook"))
    assertTrue("facebook" in LOGIN_PROVIDERS)
    assertTrue(validLogin("facebook", "zuck.atlas"))
    assertTrue(validLogin("facebook", "100004123456789"))
    assertTrue(validLogin("facebook", "me@example.com"))
    assertTrue(validLogin("facebook", "+1 650 555 0100"))
    assertFalse(validLogin("facebook", "  "))
    assertFalse(validLogin("facebook", "me@"))
    assertNull(idValueError("facebook", "zuck"))
    assertEquals("邮箱地址格式不对", idValueError("facebook", "a@b"))
    assertTrue(idValueError("facebook", "")!!.contains("Facebook"))
    // same thing typed differently is one identity
    assertEquals(idKey("login", "facebook", "Zuck.Atlas"), idKey(f))
    assertEquals(idKey("login", "facebook", "ME@example.com"), idKey("login", "facebook", "me@example.com"))
    assertEquals(idKey("login", "facebook", "+86 138 0000 1234"), idKey("login", "facebook", "13800001234"))
    assertTrue(idKey(f) != idKey("login", "wechat", "zuck.atlas"))
    // round trip with bindings, and a decode with an unknown provider never fails
    val d = AtlasData(identities = listOf(Identity("e1", "email", "me@example.com"), Identity("p1", "phone", "+86 138 0000 1234"), f.withBinds(listOf("p1", "e1"))))
    val back = decodeAtlas(encodeAtlas(d))
    assertEquals("facebook", back.identities[2].provider)
    assertEquals(listOf("p1", "e1"), back.identities[2].bindIds)
    assertTrue(back.identities[2].isFacebook)
    val odd = decodeAtlas("""{"identities":[{"id":"x","type":"login","provider":"facebook","value":"a","via":"e","vias":["e","p"]},{"id":"y","type":"login","provider":"line","value":"b"}],"accounts":[]}""")
    assertEquals(2, odd.identities.size)
    assertTrue(odd.identities[1].isWechat)   // unknown providers read as 微信, as before
    // a Facebook typed as an email / phone you already have binds to it
    assertEquals(listOf("e1"), autoBinds(d, "facebook", "Me@Example.com"))
    assertEquals(listOf("p1"), autoBinds(d, "facebook", "138 0000 1234"))
    assertEquals(emptyList<String>(), autoBinds(d, "facebook", "zuck.atlas"))
    assertEquals(emptyList<String>(), autoBinds(d, "qq", "138 0000 1234"))
    assertEquals(listOf("e1"), autoBinds(d, "qq", "me@example.com"))
    // group name only changes once there is a Facebook card
    assertEquals("社交账号", loginGroupName(d))
    assertEquals("微信 / QQ", loginGroupName(AtlasData(identities = listOf(Identity("q", "login", "10001", provider = "qq")))))
  }
}
