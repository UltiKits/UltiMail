package com.ultikits.plugins.mail;

import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Startup gate: an old framework must stop {@code registerSelf} with a rendered refusal line
 * before any enable work (config scan, listener, command) happens; unknown versions warn and
 * continue. 6.x's companion test of the framework's own registration branch is dropped: it poked
 * at 6.3 internals ({@code PluginManager#attemptPluginRegistration}) that 7.x does not promise.
 */
class StartupRefusalTest {

    @ParameterizedTest
    @CsvSource({"en,UltiMail needs UltiTools 7.15.0,server: 1.21.11, UltiTools: 7.7.4",
                "zh,UltiMail 需要 UltiTools 7.15.0,server：1.21.11，UltiTools：7.7.4"})
    void refusesBeforeEnableWork(String language, String text, String versionPair) {
        UltiMail module = module(language);
        when(module.runningMinecraftVersion()).thenReturn("1.21.11");
        when(module.runningFrameworkVersion()).thenReturn("7.7.4");

        assertThat(module.registerSelf()).isFalse();

        verify(module.getLogger()).error(contains(text));
        verify(module.getLogger()).error(contains(versionPair));
        verify(module.getLogger(), never()).info(anyString());
        verify(module, never()).operatorConfigFile();
    }

    @ParameterizedTest
    @CsvSource({"1.21.11,", ","})
    void absentVersionsWarnAndContinue(String minecraft, String framework) {
        UltiMail module = module("en");
        when(module.runningMinecraftVersion()).thenReturn(minecraft);
        when(module.runningFrameworkVersion()).thenReturn(framework);
        assertThat(module.registerSelf()).isTrue();
        verify(module.getLogger()).warn(contains("server: " + minecraft + ", UltiTools: " + framework));
        verify(module.getLogger()).info(contains("UltiMail"));
        verify(module.getLogger(), never()).error(anyString());
    }

    @ParameterizedTest
    @CsvSource({"1.20.6,garbage", "1.21.11,6.x.0", ",6.4oops", "1.20.6,-7"})
    void unparseableFrameworkIsUnknown(String minecraft, String framework) {
        UltiMail module = module("en");
        when(module.runningMinecraftVersion()).thenReturn(minecraft);
        when(module.runningFrameworkVersion()).thenReturn(framework);
        assertThat(module.registerSelf()).isTrue();
        verify(module.getLogger()).warn(contains("server: " + minecraft + ", UltiTools: " + framework));
    }

    @ParameterizedTest
    @CsvSource({"garbage,7.15.0", "1.20.6,7.15.0", ",7.15"})
    void unparseableServerWithCurrentFrameworkIsAllowedSilently(String minecraft, String framework) {
        // The framework alone decides; an odd server string never blocks a 7.15 core.
        UltiMail module = module("en");
        when(module.runningMinecraftVersion()).thenReturn(minecraft);
        when(module.runningFrameworkVersion()).thenReturn(framework);
        assertThat(module.registerSelf()).isTrue();
        verify(module.getLogger(), never()).warn(anyString());
        verify(module.getLogger(), never()).error(anyString());
    }

    @Test
    void absentCoreVersionIsUnknown() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            org.bukkit.plugin.PluginManager plugins = mock(org.bukkit.plugin.PluginManager.class);
            bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
            UltiMail module = mock(UltiMail.class);
            when(module.runningFrameworkVersion()).thenCallRealMethod();
            assertThat(module.runningFrameworkVersion()).isNull();
        }
    }

    @Test
    void currentFrameworkIsAllowed() {
        UltiMail module = module("en");
        when(module.runningMinecraftVersion()).thenReturn("26.3");
        when(module.runningFrameworkVersion()).thenReturn("7.15.0");
        assertThat(module.registerSelf()).isTrue();
        verify(module.getLogger()).info(contains("UltiMail"));
        verify(module.getLogger(), never()).warn(anyString());
        verify(module.getLogger(), never()).error(anyString());
    }

    private UltiMail module(String language) {
        UltiMail module = mock(UltiMail.class);
        PluginLogger logger = mock(PluginLogger.class);
        lenient().when(module.getLogger()).thenReturn(logger);
        lenient().when(module.registerSelf()).thenCallRealMethod();
        // registerSelf renders its console lines through the injected message service.
        try {
            Field field = UltiMail.class.getDeclaredField("messages");
            field.setAccessible(true);
            field.set(module, TestMessages.forCode(language));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return module;
    }
}
