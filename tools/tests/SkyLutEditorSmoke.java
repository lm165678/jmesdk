package com.jme3.gde.texturetools;

import com.jme3.environment.sky.AtmosphereSettings;
import com.jme3.environment.sky.SkyLutAsset;
import com.jme3.environment.sky.SkyLutGenerator;
import com.jme3.environment.sky.SkySettings;
import com.jme3.export.binary.BinaryImporter;
import com.jme3.gde.terraineditor.sky.SkyWizardPanel;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.openide.WizardValidationException;

/** Isolated EDT/input and actual optical-LUT export regression; no SDK launch. */
public final class SkyLutEditorSmoke {
    private SkyLutEditorSmoke() {
    }

    public static void main(String[] args) throws Exception {
        AtomicReference<SkyLutPanel> panel = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                SkyWizardPanel wizard = new SkyWizardPanel(null);
                require(((JComboBox<?>) field(wizard, "mode")).getSelectedItem() == SkySettings.Mode.Texture,
                        "Creation must retain the Texture default");
                try {
                    wizard.validate();
                    throw new AssertionError("Empty texture source was accepted");
                } catch (WizardValidationException expected) {
                    // Required texture validation is independent from the engine loader.
                }
                @SuppressWarnings("unchecked")
                JComboBox<SkySettings.Mode> modes = (JComboBox<SkySettings.Mode>) field(wizard, "mode");
                modes.setSelectedItem(SkySettings.Mode.SolidColor);
                wizard.validate();
                modes.setSelectedItem(SkySettings.Mode.PhysicalAtmosphere);
                wizard.validate();
                SkyLutPanel value = new SkyLutPanel();
                AtmosphereSettings defaults = (AtmosphereSettings) invoke(value, "snapshot");
                require(defaults.getOpticalRevision() == new AtmosphereSettings().getOpticalRevision(),
                        "EDT numeric formatting changed default optical coefficients");
                panel.set(value);
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        });

        AtmosphereSettings settings = new AtmosphereSettings();
        settings.setTransmittanceWidth(8);
        settings.setTransmittanceHeight(4);
        settings.setMultiScatteringSize(4);
        settings.setTransmittanceSamples(4);
        settings.setScatteringSamples(4);
        settings.setMultiScatteringSamples(4);
        SkyLutAsset lut = SkyLutGenerator.generate(settings);
        require(lut.matches(settings), "Generated optical payload mismatch");
        for (float value : lut.getTransmittance()) {
            require(Float.isFinite(value) && value >= 0 && value <= 1, "Invalid transmittance");
        }
        for (float value : lut.getMultiScattering()) {
            require(Float.isFinite(value) && value >= 0, "Invalid multiple scattering");
        }
        Path root = Files.createTempDirectory(Path.of(args[0]), "sky-export-");
        var targets = SkyLutExport.write(root, "Textures/Sky/Earth", lut, settings, false);
        byte[] originalLut = Files.readAllBytes(targets.get(0));
        byte[] originalSettings = Files.readAllBytes(targets.get(1));
        SkyLutAsset loaded = (SkyLutAsset) new BinaryImporter().load(targets.get(0).toFile());
        SkySettings source = (SkySettings) new BinaryImporter().load(targets.get(1).toFile());
        if (!loaded.matches(source.getAtmosphere())) {
            System.out.println("LUT signatures original=" + settings.getOpticalRevision()
                    + " payload=" + loaded.getOpticalSignature() + " settings=" + source.getAtmosphere().getOpticalRevision());
            for (Method method : AtmosphereSettings.class.getMethods()) {
                if (method.getName().startsWith("get") && method.getParameterCount() == 0) {
                    Object before = method.invoke(settings);
                    Object after = method.invoke(source.getAtmosphere());
                    if (!java.util.Objects.equals(before, after)) {
                        System.out.println(method.getName() + ": " + before + " -> " + after);
                    }
                }
            }
            throw new AssertionError("Exported settings do not match LUT");
        }
        require(source.getMode() == SkySettings.Mode.PhysicalAtmosphere, "Exported mode mismatch");
        require("Textures/Sky/Earth.sky-lut.j3o".equals(source.getLutAssetPath()), "Asset key was not relative");
        com.jme3.asset.DesktopAssetManager assets = new com.jme3.asset.DesktopAssetManager(true);
        assets.registerLocator(root.toString(), com.jme3.asset.plugins.FileLocator.class);
        SkyLutAsset runtimeLut = assets.loadAsset(new com.jme3.asset.AssetKey<>(source.getLutAssetPath()));
        SkySettings runtimeSettings = assets.loadAsset(new com.jme3.asset.AssetKey<>("Textures/Sky/Earth.sky-settings.j3o"));
        require(runtimeLut.matches(runtimeSettings.getAtmosphere()), "Ordinary asset-manager loading did not preserve the exported pair");
        try {
            SkyLutExport.write(root, "Textures/Sky/Earth", lut, settings, false);
            throw new AssertionError("Unconfirmed replacement accepted");
        } catch (java.nio.file.FileAlreadyExistsException expected) {
            // Original data must survive a refused publication.
        }
        require(Arrays.equals(originalLut, Files.readAllBytes(targets.get(0))), "Refused export changed LUT");
        require(Arrays.equals(originalSettings, Files.readAllBytes(targets.get(1))), "Refused export changed settings");
        AtmosphereSettings changed = settings.clone();
        changed.setMieScattering(changed.getMieScattering() * 2);
        try {
            SkyLutExport.write(root, "Textures/Sky/Earth", lut, changed, true);
            throw new AssertionError("Stale LUT exported with changed parameters");
        } catch (java.io.IOException expected) {
            // Validation and serialization precede publication.
        }
        require(Arrays.equals(originalLut, Files.readAllBytes(targets.get(0))), "Mismatch changed LUT");
        try {
            SkyLutExport.targets(root, "../outside");
            throw new AssertionError("Traversal output accepted");
        } catch (IllegalArgumentException expected) {
            // Asset keys cannot escape the project.
        }
        SwingUtilities.invokeAndWait(() -> panel.get().close());
        System.out.println("SKY_LUT_EDITOR_SMOKE_PASS " + root);
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static Object invoke(Object owner, String name) throws Exception {
        Method method = owner.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(owner);
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
