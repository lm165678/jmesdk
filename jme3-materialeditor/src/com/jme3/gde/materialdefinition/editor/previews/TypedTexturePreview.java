package com.jme3.gde.materialdefinition.editor.previews;

import com.jme3.asset.TextureKey;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.shader.ShaderNodeVariable;
import com.jme3.texture.Image;
import com.jme3.texture.Texture;
import com.jme3.texture.TextureArray;
import com.jme3.texture.image.ColorSpace;
import com.jme3.texture.plugins.ktx.KTXWriter;
import com.jme3.util.BufferUtils;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import javax.imageio.ImageIO;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import org.openide.filesystems.FileUtil;

/**
 * Assigns a single project asset to a volume or array parameter.
 *
 * <p>第一步：点击节点上的资产按钮，选择 Assets 下的 KTX 1 体积／数组纹理，
 * 体积节点也可以选择引擎支持的 DDS 体积纹理。
 * 第二步：数组节点可用 Create Array… 从同尺寸图片创建 KTX，按列表顺序从第 0 层开始。
 * 勾选 Linear data 可让法线、遮罩等数据保持线性。第三步：保存 J3MD，
 * 然后创建材质实例继承该资产。Clear 仅清除默认引用，不删除文件。</p>
 *
 * <p>Decoding and array creation run on a worker. The graph is edited on the EDT.</p>
 */
final class TypedTexturePreview extends BasePreview {
    private final ProjectAssetManager assets;
    private final Texture.Type type;
    private final JButton choose;
    private boolean disposed;

    TypedTexturePreview(ShaderNodeVariable output, ProjectAssetManager assets, Texture.Type type) {
        super(output);
        this.assets = assets;
        this.type = type;
        String value = currentValue();
        String name = value.isEmpty() ? "Choose…" : value.substring(value.lastIndexOf('/') + 1).replace("\"", "");
        choose = new JButton(name.length() > 19 ? name.substring(0, 16) + "…" : name);
        choose.setToolTipText(value.isEmpty() ? "Select a " + type + " texture from this project" : value);
        choose.addActionListener(event -> chooseAsset());
        add(choose);
        if (type == Texture.Type.TwoDimensionalArray) {
            JButton create = new JButton("Create Array…");
            create.addActionListener(event -> createArray());
            add(create);
        }
        JButton clear = new JButton("Clear");
        clear.setEnabled(!value.isEmpty());
        clear.addActionListener(event -> firePropertyChange(MATERIAL_DEFAULT, currentValue(), ""));
        add(clear);
    }

    private void chooseAsset() {
        File folder = FileUtil.toFile(assets.getAssetFolder());
        JFileChooser chooser = new JFileChooser(folder);
        chooser.setAcceptAllFileFilterUsed(false);
        if (type == Texture.Type.TwoDimensionalArray) {
            chooser.setFileFilter(new FileNameExtensionFilter("KTX 1 texture array", "ktx"));
        } else {
            chooser.setFileFilter(new FileNameExtensionFilter("KTX 1 or DDS volume texture", "ktx", "dds"));
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path path = chooser.getSelectedFile().toPath();
            assign(() -> validate(path));
        }
    }

    private String validate(Path path) throws IOException {
        Path root = FileUtil.toFile(assets.getAssetFolder()).toPath().toRealPath();
        Path file = path.toRealPath();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            throw new IOException("Choose a texture inside this project's Assets folder.");
        }
        String name = root.relativize(file).toString().replace(File.separatorChar, '/');
        if (name.indexOf('"') >= 0) {
            throw new IOException("The asset key must not contain a double quote.");
        }
        TextureKey key = new TextureKey(name, false);
        if (name.toLowerCase(Locale.ROOT).endsWith(".ktx")) {
            key.setTextureTypeHint(type);
        }
        key.setGenerateMips(true);
        Texture texture = assets.loadTexture(key);
        if (texture.getType() != type || texture.getImage() == null) {
            throw new IOException("This asset is not a " + type + " texture: " + name);
        }
        return name;
    }

    private void assign(Callable<String> load) {
        choose.setEnabled(false);
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return load.call();
            }

            @Override
            protected void done() {
                if (disposed) {
                    return;
                }
                choose.setEnabled(true);
                try {
                    firePropertyChange(MATERIAL_DEFAULT, currentValue(), '"' + get() + '"');
                } catch (ExecutionException failure) {
                    JOptionPane.showMessageDialog(TypedTexturePreview.this, failure.getCause().getMessage(),
                            "Texture assignment", JOptionPane.ERROR_MESSAGE);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void createArray() {
        if (!choose.isEnabled()) {
            return;
        }
        File folder = FileUtil.toFile(assets.getAssetFolder());
        JFileChooser sources = new JFileChooser(folder);
        sources.setFileFilter(new FileNameExtensionFilter("PNG or JPEG images", "png", "jpg", "jpeg"));
        sources.setAcceptAllFileFilterUsed(false);
        sources.setMultiSelectionEnabled(true);
        if (sources.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        DefaultListModel<File> layers = new DefaultListModel<>();
        layers.addAll(List.of(sources.getSelectedFiles()));
        JList<File> order = new JList<>(layers);
        order.setSelectedIndex(0);
        JScrollPane layerScroll = new JScrollPane(order);
        layerScroll.setPreferredSize(new Dimension(420, 140));
        JButton up = new JButton("Move Up");
        JButton down = new JButton("Move Down");
        up.addActionListener(event -> moveLayer(order, layers, -1));
        down.addActionListener(event -> moveLayer(order, layers, 1));
        javax.swing.JCheckBox linear = new javax.swing.JCheckBox("Linear data");
        JPanel controls = new JPanel();
        controls.add(up);
        controls.add(down);
        controls.add(linear);
        if (JOptionPane.showConfirmDialog(this, new Object[]{"Layer order (starts at 0)", layerScroll, controls},
                "Create Texture Array", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            return;
        }

        JFileChooser save = new JFileChooser(folder);
        save.setFileFilter(new FileNameExtensionFilter("KTX 1 texture array", "ktx"));
        save.setSelectedFile(new File(folder, "TextureArray.ktx"));
        if (save.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path target = save.getSelectedFile().toPath();
            if (!target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ktx")) {
                target = target.resolveSibling(target.getFileName() + ".ktx");
            }
            Path output = target;
            List<File> selected = java.util.Collections.list(layers.elements());
            ColorSpace colorSpace = linear.isSelected() ? ColorSpace.Linear : ColorSpace.sRGB;
            assign(() -> {
                createArrayAsset(folder.toPath(), output, selected, colorSpace);
                return validate(output);
            });
        }
    }

    private static void moveLayer(JList<File> order, DefaultListModel<File> layers, int direction) {
        int selected = order.getSelectedIndex();
        int destination = selected + direction;
        if (selected >= 0 && destination >= 0 && destination < layers.size()) {
            File layer = layers.remove(selected);
            layers.add(destination, layer);
            order.setSelectedIndex(destination);
            order.ensureIndexIsVisible(destination);
        }
    }

    static void createArrayAsset(Path root, Path output, List<File> layers, ColorSpace colorSpace) throws IOException {
        Path parent = output.toAbsolutePath().getParent().toRealPath();
        if (!parent.startsWith(root.toRealPath()) || layers.isEmpty()) {
            throw new IOException("Choose one or more layers and save inside this project's Assets folder.");
        }
        Path target = parent.resolve(output.getFileName());
        if (Files.exists(target)) {
            throw new IOException("A file already exists at " + target);
        }

        List<Image> images = new ArrayList<>(layers.size());
        for (File layer : layers) {
            BufferedImage source = ImageIO.read(layer);
            if (source == null) {
                throw new IOException("Cannot decode image: " + layer.getName());
            }
            int width = source.getWidth();
            int height = source.getHeight();
            if (!images.isEmpty() && (images.getFirst().getWidth() != width || images.getFirst().getHeight() != height)) {
                throw new IOException("All array layers must have the same dimensions: " + layer.getName());
            }
            ByteBuffer rgba = BufferUtils.createByteBuffer(Math.multiplyExact(Math.multiplyExact(width, height), 4));
            for (int y = height - 1; y >= 0; y--) {
                for (int pixel : source.getRGB(0, y, width, 1, null, 0, width)) {
                    rgba.put((byte) (pixel >> 16)).put((byte) (pixel >> 8)).put((byte) pixel).put((byte) (pixel >> 24));
                }
            }
            rgba.flip();
            images.add(new Image(Image.Format.RGBA8, width, height, rgba, colorSpace));
        }

        Path staging = Files.createTempFile(parent, ".texture-array-", ".tmp");
        try {
            Image image = new TextureArray(images).getImage();
            new KTXWriter(parent.toString()).write(image, TextureArray.class, staging.getFileName().toString());
            long payloadSize = (long) image.getWidth() * image.getHeight() * 4 * images.size();
            if (Files.size(staging) < 64L + payloadSize) {
                throw new IOException("Unable to write the complete texture array.");
            }
            Files.move(staging, target);
            FileUtil.refreshFor(target.toFile());
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    @Override
    public void cleanup() {
        disposed = true;
    }
}
