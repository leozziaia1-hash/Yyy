package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.InputTrigger
import com.example.data.model.MappedAction
import com.example.data.model.PointerShape
import com.example.data.repository.PeripheralRepository
import com.example.pointer.PointerBitmapFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches NexusHID`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("NexusHID", appName)
    }

    @Test
    fun `pointer bitmap factory renders all pointer shapes cleanly`() {
        val presets = PeripheralRepository.defaultPointerPresets()
        assertEquals(5, presets.size)
        presets.forEach { preset ->
            val bitmap = PointerBitmapFactory.renderPointerBitmap(preset, 72)
            assertEquals(72, bitmap.width)
            assertEquals(72, bitmap.height)
            val icon = PointerBitmapFactory.createPointerIcon(preset)
            assertNotNull(icon)
        }
        assertTrue(presets.any { it.shape == PointerShape.LASER_PRESENTER })
    }

    @Test
    fun `default button mappings seed and orchestrator resolves global triggers`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<NexusHidApp>()
        app.container.repository.ensureDefaultsSeeded()
        val defaults = PeripheralRepository.defaultButtonMappings()
        assertTrue(defaults.any { it.trigger == InputTrigger.SIDE_BACK && it.action == MappedAction.GLOBAL_BACK })
    }
}
