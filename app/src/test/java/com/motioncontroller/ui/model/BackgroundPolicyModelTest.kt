package com.motioncontroller.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPolicyModelTest {

    @Test
    fun xiaomiListContainingPackageIsUnrestricted() {
        val raw = "com.motioncontroller, com.mi.health, com.bjsm.dungeonlabs4"
        assertEquals(
            BackgroundPolicyStatus.UNRESTRICTED,
            BackgroundPolicyModel.evaluate("Xiaomi", raw, "com.motioncontroller"),
        )
    }

    @Test
    fun xiaomiListWithoutPackageIsRestricted() {
        val raw = "com.mi.health, com.bjsm.dungeonlabs4"
        assertEquals(
            BackgroundPolicyStatus.RESTRICTED,
            BackgroundPolicyModel.evaluate("Xiaomi", raw, "com.motioncontroller"),
        )
    }

    @Test
    fun blankOrNullListIsUnknown() {
        assertEquals(
            BackgroundPolicyStatus.UNKNOWN,
            BackgroundPolicyModel.evaluate("Xiaomi", null, "com.motioncontroller"),
        )
        assertEquals(
            BackgroundPolicyStatus.UNKNOWN,
            BackgroundPolicyModel.evaluate("Xiaomi", "  ", "com.motioncontroller"),
        )
    }

    @Test
    fun nonXiaomiDeviceIsNotApplicable() {
        assertEquals(
            BackgroundPolicyStatus.NOT_APPLICABLE,
            BackgroundPolicyModel.evaluate("Google", null, "com.motioncontroller"),
        )
        assertEquals(
            BackgroundPolicyStatus.NOT_APPLICABLE,
            BackgroundPolicyModel.evaluate("samsung", "com.motioncontroller", "com.motioncontroller"),
        )
    }

    @Test
    fun redmiAndPocoManufacturersAreRecognized() {
        assertTrue(BackgroundPolicyModel.isXiaomiManufacturer("Redmi"))
        assertTrue(BackgroundPolicyModel.isXiaomiManufacturer("POCO"))
        assertTrue(BackgroundPolicyModel.isXiaomiManufacturer("Xiaomi"))
        assertFalse(BackgroundPolicyModel.isXiaomiManufacturer("OnePlus"))
        assertFalse(BackgroundPolicyModel.isXiaomiManufacturer(null))
    }

    @Test
    fun listParsingTrimsWhitespaceAndDropsEmptyEntries() {
        val parsed = BackgroundPolicyModel.parsePackageList(" a.b ,, c.d,  e.f ,")
        assertEquals(setOf("a.b", "c.d", "e.f"), parsed)
        assertTrue(BackgroundPolicyModel.parsePackageList(null).isEmpty())
    }
}
