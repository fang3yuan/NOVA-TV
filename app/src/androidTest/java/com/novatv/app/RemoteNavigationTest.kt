package com.novatv.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumentation tests verifying Phase 2 Android TV D-pad navigation,
 * center/select activation, Back button focus restoration, and all rail screens.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RemoteNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun backFromHomeContent_opensNavigationRailWithSearchAndMoviesReachable() {
        // Press Back to move focus to the persistent navigation rail
        composeRule.onRoot().performKeyInput { pressKey(Key.Back) }
        composeRule.onNodeWithText("الرئيسية").assertIsFocused()

        // Navigate down to Search and activate
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithText("بحث").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithText("ابحث عن الأفلام والمسلسلات بسهولة").assertIsDisplayed()

        // Return to rail and open Movies
        composeRule.onRoot().performKeyInput { pressKey(Key.Back) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } // البث المباشر
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } // الأفلام
        composeRule.onNodeWithText("الأفلام").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithText("الأفلام الشائعة").assertIsDisplayed()
    }

    @Test
    fun settingsHubCategories_addonsSubtitlesAndPlayerSettingsReachableViaDpad() {
        composeRule.onRoot().performKeyInput { pressKey(Key.Back) }
        composeRule.onNodeWithText("الرئيسية").assertIsFocused()

        repeat(5) {
            composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        }
        composeRule.onNodeWithText("الإعدادات").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        // Metadata Configuration is initially focused in the Settings category rail
        composeRule.onNodeWithText("إعدادات الدليل والمعلومات").assertIsFocused()
        composeRule.onNodeWithText("مزود معلومات الأفلام والمسلسلات (TMDB)").assertIsDisplayed()

        // Navigate down to Addon Manager and select
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } // إدارة قوائم القنوات
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } // إدارة الإضافات
        composeRule.onNodeWithText("إدارة الإضافات").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithText("إضافة رابط إضافة Stremio").assertIsDisplayed()

        // Navigate to Subtitle Preferences and select
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } // إعدادات Xtream
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } // تفضيلات الترجمة
        composeRule.onNodeWithText("تفضيلات الترجمة").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithText("تفضيل الترجمة العربية").assertIsDisplayed()
        composeRule.onNodeWithText("مزامنة توقيت الترجمة الافتراضي").assertIsDisplayed()

        // Navigate to Player Settings and verify resolution/audio rows
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } // إعدادات المشغل
        composeRule.onNodeWithText("إعدادات المشغل").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithText("دقة العرض المفضلة").assertIsDisplayed()
    }

    @Test
    fun liveTvCategoriesAndPlaylistManager_reachableViaDpad() {
        composeRule.onRoot().performKeyInput { pressKey(Key.Back) }
        composeRule.onNodeWithText("الرئيسية").assertIsFocused()

        // Home -> Search -> Live TV
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onNodeWithText("البث المباشر").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.onNodeWithText("جميع القنوات").assertIsDisplayed()
        composeRule.onNodeWithText("الرياضة").assertIsDisplayed()
        composeRule.onNodeWithText("القوائم").assertIsDisplayed()
    }
}
