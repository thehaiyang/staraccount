package com.hy.star

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keys from newer clients on accounts (AccountSerializer + extra): kept and written back, like Model.swift. */
class AccountExtraTest {
  private fun acc(json: String) = decodeAtlas("""{"identities":[],"accounts":[$json]}""").accounts.single()
  private fun out(a: Account) = JSON.parseToJsonElement(encodeAtlas(AtlasData(accounts = listOf(a)))).jsonObject["accounts"]!!.jsonArray[0].jsonObject

  @Test fun unknownKeysArePreserved() {
    // pwAt / pwAtName (the dropped 「密码存在哪」 of a dev build) are just unknown keys now and ride along
    val a = acc("""{"id":"a5","name":"X","createdAt":1,"futureFlag":true,"futureObj":{"k":[1,"二"]},"pwAt":"1password"}""")
    assertEquals(setOf("futureFlag", "futureObj", "pwAt"), a.extra.keys)
    // edited here (like AccountForm does with copy), the newer client's keys still go back out
    val o = out(a.copy(name = "Y", updatedAt = 5.0))
    assertEquals(JsonPrimitive(true), o["futureFlag"])
    assertEquals("""{"k":[1,"二"]}""", o["futureObj"].toString())
    assertEquals("1password", o["pwAt"]!!.jsonPrimitive.content)
    assertEquals("Y", o["name"]!!.jsonPrimitive.content)
    // and survive a full round trip, the backup export and a sync merge
    val d = decodeAtlas(encodeAtlas(AtlasData(accounts = listOf(a))))
    assertEquals(a, d.accounts.single())
    val m = Merge.merge(AtlasData(accounts = listOf(a.copy(updatedAt = 1.0))), AtlasData(accounts = listOf(a.copy(updatedAt = 2.0, name = "Z"))), now = 10.0)
    assertEquals("Z", m.accounts.single().name)
    assertEquals(a.extra, m.accounts.single().extra)
  }

  @Test fun knownKeysNeverLandInExtra() {
    val a = acc("""{"id":"a6","name":"X","domain":"x.com","category":"工具","identityIds":["i"],"notes":"n","handle":"h","createdAt":1,"updatedAt":2,"demo":true}""")
    assertTrue(a.extra.isEmpty())
    assertFalse(out(a).containsKey("extra"))
  }

  @Test fun accountJsonHasNoPasswordKey() {
    // the device-only password lives in PwVault (Android Keystore), never in the account JSON / sync / backup
    val keys = (0 until Account.serializer().descriptor.elementsCount).map { Account.serializer().descriptor.getElementName(it).lowercase() }
    assertTrue(keys.none { "pass" in it || it == "pw" || it.startsWith("pw") })
  }
}
