package com.jme3.gde.cinematics;

import com.jme3.gde.core.assets.BinaryModelDataObject;
import com.jme3.gde.core.assets.ProjectAssetManager;
import com.jme3.gde.core.scene.SceneApplication;
import com.jme3.gde.core.scene.SceneRequest;
import com.jme3.anim.AnimComposer;
import com.jme3.renderer.Camera;
import com.jme3.scene.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import org.openide.filesystems.*;
import org.openide.util.RequestProcessor;

/**
 * Movie authoring on EDT; private preview/output work on a worker.
 * 第一步：保存场景并 Bind，第二步：添加轨道和关键帧，第三步：预览并保存独立 J3O。
 * 第四步：Export 输出 PNG 帧序列。关闭窗口会释放私有上下文，不修改源场景。
 */
final class MovieEditorPanel extends JPanel implements AutoCloseable {

    private MovieSequence movie = new MovieSequence();

    private final JTextField source = new JTextField(28);

    private final JSpinner fps = number(24, 1, 240);

    private final JSpinner frames = number(240, 1, 10000000);

    private final JSpinner cursor = number(0, 0, 9999999);

    private final DefaultListModel<MovieSequence.Track> tracks = new DefaultListModel<>();

    private final JList<MovieSequence.Track> list = new JList<>(tracks);

    private final DefaultTableModel keys = new DefaultTableModel(new String[] { "Frame", "Values", "Clip / CUT" }, 0);

    private final JTable keyTable = new JTable(keys);

    private final JLabel image = new JLabel("Bind a saved scene to begin", SwingConstants.CENTER);

    private final JLabel status = new JLabel("Ready");

    private final Timeline timeline = new Timeline();

    private final Map<String, String[]> targets = new LinkedHashMap<>();

    private final Map<String, String[]> parameterNames = new LinkedHashMap<>();

    private final List<String> terrains = new ArrayList<>();

    private final JTabbedPane bottom = new JTabbedPane();

    private final PathEditor paths = new PathEditor(this::change, status::setText, targets.keySet(),
            terrains, this::capture);

    private final Deque<String> undo = new ArrayDeque<>();

    private final Deque<String> redo = new ArrayDeque<>();

    private final RequestProcessor worker = new RequestProcessor("Movie editor", 1, true);

    private final AtomicBoolean busy = new AtomicBoolean();

    private final AtomicBoolean cancel = new AtomicBoolean();

    private final javax.swing.Timer timer;
    private javax.sound.sampled.Clip soundtrack;
    private long audioRequest;

    private FileObject assets;

    private Path document;

    private volatile MovieRenderSession renderer;
    private Map<String, MoviePostProcessing.Value> filters = Map.of();

    private volatile long revision;

    private volatile boolean closed;

    private boolean updating;

    private boolean dirty;

    private boolean exporting;

    MovieEditorPanel() {
        super(new BorderLayout(6, 6));
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        bar.setAlignmentX(Component.LEFT_ALIGNMENT);
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        action(bar, "Bind current saved scene", "bind", this::bindCurrent);
        action(bar, "Open movie J3O", "open", this::openFile);
        action(bar, "Save movie J3O", "save", this::saveFile);
        action(bar, "Undo", "undo", () -> history(undo, redo));
        action(bar, "Redo", "redo", () -> history(redo, undo));
        action(bar, "Play or pause", "play", this::play);
        action(bar, "First frame", "stop", () -> {
            stopPlayback();
            cursor.setValue(0);
        });
        action(bar, "Render preview", "preview", this::preview);
        button(bar, "Output & WAV", this::outputSettings);
        action(bar, "Export PNG sequence", "export", this::export);
        top.add(bar);
        JPanel fields = new JPanel(new GridBagLayout());
        fields.setAlignmentX(Component.LEFT_ALIGNMENT);
        fields.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        source.setMinimumSize(new Dimension(80, source.getPreferredSize().height));
        GridBagConstraints fieldConstraints = new GridBagConstraints();
        fieldConstraints.insets = new Insets(4, 5, 4, 5);
        fieldConstraints.gridy = 0;
        fieldConstraints.gridx = 0;
        source.setEditable(false);
        for (Object value : new Object[] { "Scene", source, "FPS", fps, "Frames", frames, "Frame", cursor }) {
            fieldConstraints.weightx = value == source ? 1 : 0;
            fieldConstraints.fill = value == source ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
            fields.add(value instanceof Component ? (Component) value : new JLabel(value.toString()), fieldConstraints);
            fieldConstraints.gridx++;
        }
        top.add(fields);
        add(top, BorderLayout.NORTH);
        list.setCellRenderer(new DefaultListCellRenderer() {

            @Override
            public Component getListCellRendererComponent(JList<?> owner, Object value, int index, boolean selected, boolean focus) {
                MovieSequence.Track track = (MovieSequence.Track) value;
                return super.getListCellRendererComponent(owner, track.name + " [" + track.kind + "]", index, selected, focus);
            }
        });
        list.addListSelectionListener(event -> {
            if (!updating && !event.getValueIsAdjusting()) {
                showKeys();
            }
        });
        JPanel left = new JPanel(new BorderLayout());
        left.add(new JScrollPane(list));
        JPanel trackButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        button(trackButtons, "Add track", this::addTrack);
        button(trackButtons, "Remove", () -> change(() -> movie.tracks.remove(list.getSelectedValue())));
        button(trackButtons, "Interpolation", this::interpolation);
        left.add(trackButtons, BorderLayout.SOUTH);
        image.setOpaque(true);
        image.setBackground(new Color(27, 31, 36));
        image.setForeground(new Color(205, 215, 225));
        image.setPreferredSize(new Dimension(640, 360));
        JSplitPane scene = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, new JScrollPane(image));
        scene.setResizeWeight(.25);
        bottom.addTab("Timeline", new JScrollPane(timeline));
        JPanel editor = new JPanel(new BorderLayout());
        keyTable.setDefaultEditor(Object.class, null);
        editor.add(new JScrollPane(keyTable));
        JPanel keyButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 4));
        button(keyButtons, "Capture key", this::capture);
        button(keyButtons, "Edit key", this::editKey);
        button(keyButtons, "Delete key", this::deleteKey);
        editor.add(keyButtons, BorderLayout.SOUTH);
        bottom.addTab("Keyframes", editor);
        bottom.addTab("Path", paths);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scene, bottom);
        split.setResizeWeight(.65);
        add(split);
        add(status, BorderLayout.SOUTH);
        fps.addChangeListener(event -> {
            if (!updating) {
                change(() -> movie.fps = (Integer) fps.getValue());
            }
        });
        frames.addChangeListener(event -> {
            if (!updating) {
                change(() -> movie.frames = (Integer) frames.getValue());
            }
        });
        cursor.addChangeListener(event -> {
            timeline.repaint();
            if (!updating) {
                paths.cursor((Integer) cursor.getValue());
                preview();
            }
        });
        timer = new javax.swing.Timer(1000 / 24, event -> {
            int next = (Integer) cursor.getValue() + 1;
            if (next >= movie.frames) {
                stopPlayback();
            } else if (!busy.get()) {
                cursor.setValue(next);
            }
        });
    }

    void reopen() {
        closed = false;
    }

    boolean canClose() {
        return !exporting && (!dirty || JOptionPane.showConfirmDialog(this, "Discard unsaved movie edits?", "Unsaved movie", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION);
    }

    void bind(BinaryModelDataObject data) {
        ProjectAssetManager manager = data.getLookup().lookup(ProjectAssetManager.class);
        if (manager != null) {
            bind(manager, data.getPrimaryFile());
        }
    }

    private void bindCurrent() {
        SceneRequest request = SceneApplication.getApplication().getCurrentSceneRequest();
        if (request == null || request.getDataObject() == null) {
            error(new IllegalStateException("Open and save a scene first"));
            return;
        }
        bind(request.getManager(), request.getDataObject().getPrimaryFile());
    }

    private void bind(ProjectAssetManager manager, FileObject file) {
        if (!canClose()) {
            return;
        }
        String path = FileUtil.getRelativePath(manager.getAssetFolder(), file);
        if (path == null) {
            error(new IllegalArgumentException("Scene is outside project assets"));
            return;
        }
        movie = new MovieSequence();
        paths.stop();
        movie.source = path;
        filters = Map.of();
        assets = manager.getAssetFolder();
        targets.clear();
        terrains.clear();
        parameterNames.clear();
        document = null;
        dirty = false;
        undo.clear();
        redo.clear();
        invalidatePreview();
        refresh();
        inspect();
    }

    private void inspect() {
        FileObject folder = assets;
        String path = movie.source;
        long version = revision;
        worker.post(() -> {
            try {
                Spatial scene = new ProjectAssetManager(folder).loadModel(path);
                String saved = scene.getUserData(MovieSequence.DATA);
                MovieSequence savedMovie = saved == null ? null : MovieSequence.decode(saved);
                if (savedMovie != null) {
                    scene = new ProjectAssetManager(folder).loadModel(savedMovie.source);
                }
                Map<String, String[]> result = new LinkedHashMap<>();
                List<String> surfaces = new ArrayList<>();
                collect(scene, ".", result, surfaces);
                Map<String, String[]> parameters = new LinkedHashMap<>();
                collectParameters(scene, ".", parameters);
                EventQueue.invokeLater(() -> {
                    if (!closed && version == revision) {
                        if (savedMovie != null) {
                            movie = savedMovie;
                            document = FileUtil.toFile(folder).toPath().resolve(path);
                            invalidatePreview();
                            refresh();
                        }
                        targets.clear();
                        targets.putAll(result);
                        terrains.clear();
                        terrains.addAll(surfaces);
                        parameterNames.clear();
                        parameterNames.putAll(parameters);
                        status.setText("Scene ready — render a preview to populate the FPP filter list");
                    }
                });
            } catch (Exception failure) {
                EventQueue.invokeLater(() -> error(failure));
            }
        });
    }

    private static void collect(Spatial spatial, String path, Map<String, String[]> output, List<String> surfaces) {
        if (spatial instanceof com.jme3.terrain.geomipmap.TerrainQuad
                && !(spatial.getParent() instanceof com.jme3.terrain.geomipmap.TerrainQuad)) {
            surfaces.add(path);
        }
        AnimComposer composer = spatial.getControl(AnimComposer.class);
        output.put(path, composer == null ? new String[0] : composer.getAnimClipsNames().toArray(String[]::new));
        if (spatial instanceof Node node) {
            for (int i = 0; i < node.getQuantity(); i++) {
                Spatial child = node.getChild(i);
                collect(child, MoviePlayback.childPath(path, i, child.getName()), output, surfaces);
            }
        }
    }

    private static void collectParameters(Spatial spatial, String path, Map<String, String[]> result) {
        String definition = spatial.getUserData(com.jme3.anim.graph.AnimationGraph.USER_DATA);
        if (definition != null && spatial.getControl(AnimComposer.class) != null) {
            var graph = com.jme3.anim.graph.AnimationGraph.decode(definition);
            for (MovieSequence.Kind kind : new MovieSequence.Kind[] { MovieSequence.Kind.FLOAT, MovieSequence.Kind.BOOLEAN, MovieSequence.Kind.TRIGGER }) {
                var type = kind == MovieSequence.Kind.FLOAT ? com.jme3.anim.graph.AnimationGraph.Type.FLOAT : kind == MovieSequence.Kind.TRIGGER ? com.jme3.anim.graph.AnimationGraph.Type.TRIGGER : com.jme3.anim.graph.AnimationGraph.Type.BOOLEAN;
                result.put(path + "#" + kind, graph.parameters.stream().filter(parameter -> parameter.type == type).map(parameter -> parameter.name).toArray(String[]::new));
            }
        }
        if (spatial instanceof Node node) {
            for (int i = 0; i < node.getQuantity(); i++) {
                Spatial child = node.getChild(i);
                collectParameters(child, MoviePlayback.childPath(path, i, child.getName()), result);
            }
        }
    }

    private void addTrack() {
        if (assets == null || exporting) {
            return;
        }
        if (targets.isEmpty()) {
            status.setText("Wait until the source scene is ready before adding tracks");
            return;
        }
        JTextField name = new JTextField("Track " + (tracks.size() + 1));
        JComboBox<MovieSequence.Kind> kind = new JComboBox<>(MovieSequence.Kind.values());
        JComboBox<String> target = new JComboBox<>();
        JTextField search = PathEditor.targetFilter(targets.keySet(), target);
        JCheckBox camera = new JCheckBox("Output camera");
        camera.addActionListener(event -> target.setEnabled(!camera.isSelected()));
        JComboBox<String> parameter = new JComboBox<>();
        JComboBox<String> filter = new JComboBox<>(filters.keySet().stream()
                .map(id -> id.substring(0, id.indexOf('.'))).distinct().toArray(String[]::new));
        filter.setEnabled(false);
        Runnable updateParameters = () -> {
            parameter.removeAllItems();
            boolean post = kind.getSelectedItem() == MovieSequence.Kind.FPP;
            filter.setEnabled(post);
            search.setEnabled(!post);
            if (post) {
                String prefix = filter.getSelectedItem() + ".";
                parameter.setEnabled(true);
                filters.keySet().stream().filter(id -> id.startsWith(prefix))
                        .forEach(id -> parameter.addItem(id.substring(prefix.length())));
                return;
            }
            boolean enabled = kind.getSelectedItem() == MovieSequence.Kind.FLOAT || kind.getSelectedItem() == MovieSequence.Kind.BOOLEAN || kind.getSelectedItem() == MovieSequence.Kind.TRIGGER;
            parameter.setEnabled(enabled);
            if (enabled) {
                for (String nameValue : parameterNames.getOrDefault(target.getSelectedItem() + "#" + kind.getSelectedItem(), new String[0])) {
                    parameter.addItem(nameValue);
                }
            }
        };
        camera.setEnabled(false);
        kind.addActionListener(event -> {
            camera.setEnabled(kind.getSelectedItem() == MovieSequence.Kind.PATH);
            camera.setSelected(false);
            target.setEnabled(kind.getSelectedItem() != MovieSequence.Kind.CAMERA
                    && kind.getSelectedItem() != MovieSequence.Kind.FPP);
            updateParameters.run();
        });
        filter.addActionListener(event -> updateParameters.run());
        target.addActionListener(event -> updateParameters.run());
        target.addPropertyChangeListener("model", event -> updateParameters.run());
        target.setEnabled(kind.getSelectedItem() != MovieSequence.Kind.CAMERA);
        updateParameters.run();
        if (confirm(form("Name", name, "Type", kind, "Find node", search, "Target", target, "PATH destination", camera,
                "FPP filter", filter, "Parameter", parameter), "Add movie track")) {
            int previousCount = movie.tracks.size();
            change(() -> {
                MovieSequence.Kind selectedKind = (MovieSequence.Kind) kind.getSelectedItem();
                if (selectedKind == MovieSequence.Kind.FPP) {
                    String targetId = (String) filter.getSelectedItem();
                    String field = (String) parameter.getSelectedItem();
                    var value = filters.get(targetId + "." + field);
                    if (value == null) {
                        throw new IllegalArgumentException("Preview the saved scene with post-processing enabled first.");
                    }
                    String label = name.getText().trim();
                    if (label.equals("Track " + (tracks.size() + 1))) {
                        label = targetId + " / " + field;
                    }
                    var track = new MovieSequence.Track(label, selectedKind, targetId, field);
                    if (value.type().equals("boolean")) {
                        track.interpolation = MovieSequence.Interpolation.STEP;
                    }
                    track.put(new MovieSequence.Key(0, new float[]{value.initial()}, ""));
                    movie.tracks.add(track);
                    return;
                }
                if (target.isEnabled() && target.getSelectedItem() == null) {
                    throw new IllegalArgumentException("Select an existing target node");
                }
                String selectedTarget = Objects.toString(target.getSelectedItem(), ".");
                if (selectedKind == MovieSequence.Kind.CLIP && targets.getOrDefault(selectedTarget, new String[0]).length == 0) {
                    throw new IllegalArgumentException("Choose a target containing animation clips");
                }
                MovieSequence.Track added = new MovieSequence.Track(name.getText().trim(), selectedKind,
                        camera.isSelected() ? MoviePath.CAMERA : selectedTarget, Objects.toString(parameter.getSelectedItem(), ""));
                if (added.path != null) {
                    added.put(new MovieSequence.Key(0, new float[]{0}, "LINEAR"));
                    if (movie.frames > 1) {
                        added.put(new MovieSequence.Key(movie.frames - 1, new float[]{1}, "LINEAR"));
                    }
                }
                movie.tracks.add(added);
            });
            if (movie.tracks.size() > previousCount) {
                list.setSelectedIndex(tracks.size() - 1);
                if (list.getSelectedValue().path != null) {
                    bottom.setSelectedComponent(paths);
                }
            }
        }
    }

    private void interpolation() {
        MovieSequence.Track track = list.getSelectedValue();
        if (track == null) {
            return;
        }
        MovieSequence.Interpolation value = (MovieSequence.Interpolation) JOptionPane.showInputDialog(this, "BOOLEAN and CLIP use stepped sampling", "Interpolation", JOptionPane.PLAIN_MESSAGE, null, MovieSequence.Interpolation.values(), track.interpolation);
        if (value != null) {
            change(() -> track.interpolation = value);
        }
    }

    private void capture() {
        MovieSequence.Track track = list.getSelectedValue();
        if (track == null || exporting) {
            return;
        }
        int at = Math.min((Integer) cursor.getValue(), movie.frames - 1);
        if (track.path != null) {
            var key = track.keys.get(at);
            if (key == null) {
                key = new MovieSequence.Key(at, new float[]{MoviePath.progress(track, at)}, "LINEAR");
            }
            keyDialog(track, key, track.keys.containsKey(at));
        } else if (track.kind == MovieSequence.Kind.FPP) {
            var previous = track.keys.floorEntry(at);
            var property = filters.get(track.target + "." + track.parameter);
            float value = previous == null ? (property == null ? 0 : property.initial()) : previous.getValue().values[0];
            keyDialog(track, track.keys.getOrDefault(at, new MovieSequence.Key(at, new float[]{value}, "")),
                    track.keys.containsKey(at));
        } else if (track.kind == MovieSequence.Kind.CAMERA) {
            SceneApplication app = SceneApplication.getApplication();
            long capturedRevision = revision;
            app.enqueue(() -> {
                Camera c = app.getCamera().clone();
                float fov = (float) Math.toDegrees(2 * Math.atan(c.getFrustumTop() / c.getFrustumNear()));
                float[] values = { c.getLocation().x, c.getLocation().y, c.getLocation().z, c.getRotation().getX(), c.getRotation().getY(), c.getRotation().getZ(), c.getRotation().getW(), c.getFrustumNear(), c.getFrustumFar(), 0, fov };
                EventQueue.invokeLater(() -> {
                    if (capturedRevision == revision && movie.tracks.contains(track)) {
                        change(() -> track.put(new MovieSequence.Key(at, values, "")));
                    }
                });
                return null;
            });
        } else if (track.kind == MovieSequence.Kind.TRANSFORM) {
            SceneApplication app = SceneApplication.getApplication();
            long version = revision;
            app.enqueue(() -> {
                try {
                    SceneRequest request = app.getCurrentSceneRequest();
                    if (request == null || request.getDataObject() == null || !movie.source.equals(FileUtil.getRelativePath(request.getManager().getAssetFolder(), request.getDataObject().getPrimaryFile()))) {
                        throw new IllegalStateException("Open the bound scene in Viewer to capture its object transforms");
                    }
                    var transform = MoviePlayback.resolve(request.getRootNode(), track.target).getLocalTransform().clone();
                    var position = transform.getTranslation();
                    var rotation = transform.getRotation();
                    var scale = transform.getScale();
                    float[] values = { position.x, position.y, position.z, rotation.getX(), rotation.getY(), rotation.getZ(), rotation.getW(), scale.x, scale.y, scale.z };
                    EventQueue.invokeLater(() -> {
                        if (version == revision) {
                            change(() -> track.put(new MovieSequence.Key(at, values, "")));
                        }
                    });
                } catch (Exception failure) {
                    EventQueue.invokeLater(() -> error(failure));
                }
                return null;
            });
        } else {
            float[] defaults = track.kind == MovieSequence.Kind.TRANSFORM ? new float[] { 0, 0, 0, 0, 0, 0, 1, 1, 1, 1 } : track.kind == MovieSequence.Kind.CLIP ? new float[] { 0, 1 } : new float[] { 0 };
            keyDialog(track, new MovieSequence.Key(at, defaults, ""), false);
        }
    }

    private void editKey() {
        MovieSequence.Track track = list.getSelectedValue();
        int row = keyTable.getSelectedRow();
        if (track != null && row >= 0 && row < track.keys.size()) {
            keyDialog(track, new ArrayList<>(track.keys.values()).get(row), true);
        }
    }

    private void keyDialog(MovieSequence.Track track, MovieSequence.Key old, boolean replace) {
        String id = track.target + "." + track.parameter;
        MovieKeyEditor editor = new MovieKeyEditor(track.kind, old, movie.frames,
                targets.getOrDefault(track.target, new String[0]), filters.get(id), id);
        if (confirm(editor, "Edit keyframe")) {
            change(() -> {
                MovieSequence.Key next = editor.key();
                if (next.frame != old.frame && track.keys.containsKey(next.frame)) {
                    throw new IllegalArgumentException("Frame already contains a key");
                }
                if (replace) {
                    track.keys.remove(old.frame);
                }
                track.put(next);
            });
        }
    }

    private void deleteKey() {
        MovieSequence.Track track = list.getSelectedValue();
        int row = keyTable.getSelectedRow();
        if (track != null && row >= 0) {
            int at = new ArrayList<>(track.keys.keySet()).get(row);
            change(() -> track.keys.remove(at));
        }
    }

    private void change(Runnable action) {
        if (updating || exporting || movie.source.isBlank()) {
            return;
        }
        String before = movie.encode();
        try {
            action.run();
            movie.validate();
            undo.push(before);
            redo.clear();
            dirty = true;
            invalidatePreview();
            refresh();
        } catch (Exception failure) {
            try {
                movie = MovieSequence.decode(before);
                refresh();
            } catch (Exception ignored) {
            }
            error(failure);
        }
    }

    private void history(Deque<String> from, Deque<String> to) {
        if (from.isEmpty() || exporting) {
            return;
        }
        try {
            to.push(movie.encode());
            movie = MovieSequence.decode(from.pop());
            dirty = true;
            invalidatePreview();
            refresh();
        } catch (Exception failure) {
            error(failure);
        }
    }

    private void refresh() {
        updating = true;
        int selected = list.getSelectedIndex();
        source.setText(movie.source);
        source.setToolTipText(movie.source);
        fps.setValue(movie.fps);
        frames.setValue(movie.frames);
        if ((Integer) cursor.getValue() >= movie.frames) {
            cursor.setValue(movie.frames - 1);
        }
        tracks.clear();
        movie.tracks.forEach(tracks::addElement);
        list.setSelectedIndex(Math.min(selected, tracks.size() - 1));
        updating = false;
        showKeys();
        timeline.revalidate();
        timeline.repaint();
    }

    private void showKeys() {
        keys.setRowCount(0);
        MovieSequence.Track track = list.getSelectedValue();
        if (track != null) {
            track.keys.values().forEach(key -> keys.addRow(new Object[] { key.frame,
                    track.path == null ? join(key.values) : String.format(Locale.ROOT, "%.2f%%", key.values[0] * 100),
                    key.text }));
        }
        keyTable.getColumnModel().getColumn(2).setHeaderValue(track != null && track.path != null
                ? "Ease to next key" : "Clip / CUT");
        keyTable.getTableHeader().repaint();
        paths.refresh(track, assets == null ? null : assets.getFileObject(movie.source), (Integer) cursor.getValue());
    }

    private void invalidatePreview() {
        stopPlayback();
        revision++;
        MovieRenderSession old = renderer;
        renderer = null;
        if (old != null) {
            old.close();
            worker.post(() -> {
                try {
                    old.awaitClosed();
                } catch (Exception failure) {
                    EventQueue.invokeLater(() -> error(failure));
                }
            });
        }
    }

    private void outputSettings() {
        if (assets == null || exporting) {
            return;
        }
        var width = number(movie.width, 16, 8192);
        var height = number(movie.height, 16, 8192);
        var wav = new JTextField(movie.soundtrack, 34);
        if (confirm(form("Output width", width, "Output height", height,
                "Preview WAV (asset path)", wav), "Movie output and sound")) {
            change(() -> {
                movie.width = (Integer) width.getValue();
                movie.height = (Integer) height.getValue();
                movie.soundtrack = wav.getText().trim().replace('\\', '/');
                if (!movie.soundtrack.isEmpty() && assets.getFileObject(movie.soundtrack) == null) {
                    throw new IllegalArgumentException("WAV asset not found");
                }
            });
        }
    }

    private void play() {
        if (timer.isRunning()) {
            stopPlayback();
        } else if (assets != null && !exporting) {
            if ((Integer) cursor.getValue() == movie.frames - 1) {
                cursor.setValue(0);
            }
            timer.setDelay(Math.max(1, 1000 / movie.fps));
            timer.start();
            preview();
            if (!movie.soundtrack.isEmpty()) {
                openSoundtrack(assets.getFileObject(movie.soundtrack), ++audioRequest);
            }
        }
    }

    private void openSoundtrack(FileObject wav, long request) {
        worker.post(() -> {
            javax.sound.sampled.Clip clip = null;
            try {
                if (wav == null || wav.getSize() > 67108864) {
                    throw new IllegalArgumentException("Choose a local PCM WAV up to 64 MiB");
                }
                try (var stream = javax.sound.sampled.AudioSystem.getAudioInputStream(FileUtil.toFile(wav))) {
                    clip = javax.sound.sampled.AudioSystem.getClip();
                    clip.open(stream);
                }
                var ready = clip;
                EventQueue.invokeLater(() -> {
                    if (request != audioRequest || closed || !timer.isRunning()) {
                        ready.close();
                    } else {
                        soundtrack = ready;
                        syncSoundtrack((Integer) cursor.getValue());
                    }
                });
            } catch (Exception error) {
                if (clip != null) {
                    clip.close();
                }
                EventQueue.invokeLater(() -> {
                    if (request == audioRequest) {
                        status.setText("Silent preview — " + error.getMessage());
                    }
                });
            }
        });
    }

    private void syncSoundtrack(int frame) {
        if (soundtrack != null) {
            long position = frame * 1000000L / movie.fps;
            if (position >= soundtrack.getMicrosecondLength()) {
                soundtrack.stop();
            } else if (!soundtrack.isRunning() || Math.abs(position - soundtrack.getMicrosecondPosition()) > 125000L) {
                soundtrack.setMicrosecondPosition(position);
                soundtrack.start();
            }
        }
    }

    private void stopPlayback() {
        audioRequest++;
        if (soundtrack != null) {
            soundtrack.stop();
            soundtrack.close();
            soundtrack = null;
        }
        if (timer != null) {
            timer.stop();
        }
    }

    private void preview() {
        if (closed || assets == null || exporting || !busy.compareAndSet(false, true)) {
            return;
        }
        int requested = Math.min((Integer) cursor.getValue(), movie.frames - 1);
        String text = movie.encode();
        FileObject folder = assets;
        long version = revision;
        worker.post(() -> {
            try {
                MovieRenderSession session = renderer;
                if (session == null) {
                    var snapshot = MovieSequence.decode(text);
                    float scale = Math.min(960f / snapshot.width, 540f / snapshot.height);
                    session = new MovieRenderSession(snapshot, folder, Math.max(16, Math.round(snapshot.width * scale)),
                            Math.max(16, Math.round(snapshot.height * scale)));
                    session.open();
                    if (version != revision || closed) {
                        session.close();
                        session.awaitClosed();
                        return;
                    }
                    renderer = session;
                }
                var pixels = session.render(requested, false).get(60, java.util.concurrent.TimeUnit.SECONDS);
                var catalog = session.filters();
                var missing = session.missingFilters();
                EventQueue.invokeLater(() -> {
                    if (version == revision && !closed) {
                        filters = catalog;
                        int width = Math.max(320, Math.min(960, image.getWidth() - 12));
                        syncSoundtrack(requested);
                        width = Math.min(width, Math.max(16, image.getHeight() - 12) * pixels.getWidth() / pixels.getHeight());
                        image.setIcon(new ImageIcon(pixels.getScaledInstance(Math.max(1, width), -1, Image.SCALE_SMOOTH)));
                        image.setText("");
                        status.setText("Frame " + requested + " / " + (movie.frames - 1)
                                + (missing.isEmpty() ? " — SDR preview" : " — Unavailable FPP " + missing));
                    }
                });
            } catch (Exception failure) {
                EventQueue.invokeLater(() -> {
                    if (version == revision && !closed) {
                        stopPlayback();
                        error(failure);
                    }
                });
            } finally {
                busy.set(false);
                EventQueue.invokeLater(() -> {
                    if (!closed && version == revision && requested != (Integer) cursor.getValue()) {
                        preview();
                    }
                });
            }
        });
    }

    private void saveFile() {
        if (assets == null || exporting) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save movie sequence J3O");
        if (document != null) {
            chooser.setSelectedFile(document.toFile());
        }
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path selected = chooser.getSelectedFile().toPath();
        if (!selected.toString().toLowerCase(Locale.ROOT).endsWith(".j3o")) {
            selected = Path.of(selected + ".j3o");
        }
        if (Files.exists(selected) && JOptionPane.showConfirmDialog(this, "Replace existing document?", "Save movie", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }
        Path original = FileUtil.toFile(assets).toPath().resolve(movie.source).toAbsolutePath().normalize();
        if (selected.toAbsolutePath().normalize().equals(original)) {
            error(new IllegalArgumentException("Save the movie as a separate J3O; the source scene is protected"));
            return;
        }
        Path destination = selected;
        String text = movie.encode();
        long version = revision;
        worker.post(() -> {
            try {
                MovieSequence.decode(text).save(destination);
                EventQueue.invokeLater(() -> {
                    if (version == revision) {
                        document = destination;
                        dirty = false;
                        status.setText("Saved " + destination);
                    }
                });
            } catch (Exception failure) {
                EventQueue.invokeLater(() -> error(failure));
            }
        });
    }

    private void openFile() {
        if (!canClose()) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Open movie sequence J3O");
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path path = chooser.getSelectedFile().toPath();
        JFileChooser folder = new JFileChooser();
        folder.setDialogTitle("Choose source project's assets directory");
        folder.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (folder.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        FileObject selected = FileUtil.toFileObject(FileUtil.normalizeFile(folder.getSelectedFile()));
        long openedRevision = revision;
        worker.post(() -> {
            try {
                MovieSequence next = MovieSequence.load(path);
                EventQueue.invokeLater(() -> {
                    if (closed || openedRevision != revision) {
                        return;
                    }
                    movie = next;
                    paths.stop();
                    filters = Map.of();
                    targets.clear();
                    terrains.clear();
                    parameterNames.clear();
                    assets = selected;
                    document = path;
                    dirty = false;
                    undo.clear();
                    redo.clear();
                    invalidatePreview();
                    refresh();
                    inspect();
                });
            } catch (Exception failure) {
                EventQueue.invokeLater(() -> error(failure));
            }
        });
    }

    private void export() {
        if (assets == null || exporting) {
            return;
        }
        stopPlayback();
        JSpinner width = number(movie.width, 16, 8192), height = number(movie.height, 16, 8192);
        JSpinner first = number(0, 0, movie.frames - 1), last = number(movie.frames - 1, 0, movie.frames - 1), warm = number(16, 0, 10000);
        if (!confirm(form("Width", width, "Height", height, "First frame", first, "Last frame inclusive", last, "Warm-up frames", warm), "Export PNG sequence")) {
            return;
        }
        int start = (Integer) first.getValue(), end = (Integer) last.getValue();
        if (end < start) {
            error(new IllegalArgumentException("Invalid output frame range"));
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Output directory — existing frames will not be overwritten");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path destination = chooser.getSelectedFile().toPath();
        String text = movie.encode();
        FileObject folder = assets;
        int w = (Integer) width.getValue(), h = (Integer) height.getValue(), warmup = (Integer) warm.getValue();
        exporting = true;
        paths.stop();
        invalidatePreview();
        cancel.set(false);
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this), "Exporting movie");
        JProgressBar progress = new JProgressBar(start, end + 1);
        progress.setStringPainted(true);
        JButton cancelButton = new JButton("Cancel");
        cancelButton.addActionListener(event -> cancel.set(true));
        dialog.add(progress);
        dialog.add(cancelButton, BorderLayout.SOUTH);
        dialog.setSize(420, 130);
        dialog.setLocationRelativeTo(this);
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        dialog.setVisible(true);
        worker.post(() -> {
            try {
                MovieExport.run(MovieSequence.decode(text), folder, destination, w, h, start, end, warmup, cancel, completed -> EventQueue.invokeLater(() -> progress.setValue(completed)));
                EventQueue.invokeLater(() -> status.setText(cancel.get() ? "Cancelled; completed frames retained" : "Export complete: " + destination));
            } catch (Exception failure) {
                EventQueue.invokeLater(() -> error(failure));
            } finally {
                EventQueue.invokeLater(() -> {
                    exporting = false;
                    dialog.dispose();
                });
            }
        });
    }

    @Override
    public void close() {
        closed = true;
        paths.stop();
        stopPlayback();
        cancel.set(true);
        invalidatePreview();
    }

    private void error(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        status.setText(Objects.toString(cause.getMessage(), cause.toString()));
        JOptionPane.showMessageDialog(this, status.getText(), "Cinematics", JOptionPane.ERROR_MESSAGE);
    }

    private boolean confirm(JPanel panel, String title) {
        return JOptionPane.showConfirmDialog(this, panel, title, JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION;
    }

    private static JSpinner number(int value, int min, int max) {
        return new JSpinner(new SpinnerNumberModel(value, min, max, 1));
    }

    private static JPanel form(Object... fields) {
        JPanel panel = new JPanel(new GridLayout(0, 2, 8, 8));
        for (int i = 0; i < fields.length; i += 2) {
            panel.add(new JLabel(fields[i].toString()));
            panel.add((Component) fields[i + 1]);
        }
        return panel;
    }

    private static void button(JComponent panel, String label, Runnable action) {
        JButton button = new JButton(label);
        button.addActionListener(event -> action.run());
        panel.add(button);
    }

    private static void action(JToolBar bar, String tooltip, String glyph, Runnable action) {
        JButton button = new JButton(new MovieIcon(glyph));
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.setMargin(new Insets(5, 5, 5, 5));
        button.addActionListener(event -> action.run());
        bar.add(button);
    }

    private static String join(float[] values) {
        StringJoiner text = new StringJoiner(", ");
        for (float value : values) {
            text.add(Float.toString(value));
        }
        return text.toString();
    }

    private final class Timeline extends JPanel {

        private int row = -1;

        private Integer dragged;

        private String before;

        Timeline() {
            setToolTipText("Drag ruler to scrub; drag a diamond to move a key");
            MouseAdapter mouse = new MouseAdapter() {

                @Override
                public void mousePressed(MouseEvent event) {
                    row = (event.getY() - 34) / 32;
                    if (!exporting && event.getY() >= 34 && row >= 0 && row < tracks.size()) {
                        for (int at : movie.tracks.get(row).keys.keySet()) {
                            if (Math.abs(event.getX() - x(at)) <= 7) {
                                dragged = at;
                                before = movie.encode();
                                list.setSelectedIndex(row);
                                return;
                            }
                        }
                    }
                    dragged = null;
                    cursor.setValue(at(event.getX()));
                }

                @Override
                public void mouseDragged(MouseEvent event) {
                    if (dragged == null) {
                        cursor.setValue(at(event.getX()));
                    } else if (!exporting) {
                        MovieSequence.Track track = movie.tracks.get(row);
                        int next = at(event.getX());
                        if (!track.keys.containsKey(next)) {
                            MovieSequence.Key key = track.keys.remove(dragged);
                            track.put(new MovieSequence.Key(next, key.values, key.text));
                            dragged = next;
                            repaint();
                        }
                    }
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    if (dragged != null && !before.equals(movie.encode())) {
                        undo.push(before);
                        redo.clear();
                        dirty = true;
                        invalidatePreview();
                        showKeys();
                    }
                    dragged = null;
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private int x(int at) {
            return 150 + at * 6;
        }

        private int at(int x) {
            return Math.max(0, Math.min(movie.frames - 1, (x - 150) / 6));
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(150 + movie.frames * 6, Math.max(160, 40 + tracks.size() * 32));
        }

        @Override
        public String getToolTipText(MouseEvent event) {
            int index = (event.getY() - 34) / 32;
            if (event.getY() >= 34 && index >= 0 && index < tracks.size()) {
                MovieSequence.Track track = tracks.get(index);
                return track.name + " — " + track.kind + " — " + track.target;
            }
            return "Drag ruler to scrub; drag a diamond to move a key";
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Rectangle clip = g.getClipBounds();
                int begin = Math.max(0, (clip.x - 150) / 6 / movie.fps * movie.fps);
                g.setColor(getForeground());
                for (int at = begin; at < movie.frames && x(at) < clip.x + clip.width; at += movie.fps) {
                    g.drawString(at + " / " + at / movie.fps + "s", x(at), 20);
                    g.drawLine(x(at), 25, x(at), getHeight());
                }
                for (int i = 0; i < tracks.size(); i++) {
                    int y = 34 + i * 32;
                    MovieSequence.Track track = tracks.get(i);
                    Graphics2D label = (Graphics2D) g.create(8, y, 130, 32);
                    label.setColor(getForeground());
                    String title = track.name;
                    FontMetrics metrics = label.getFontMetrics();
                    if (metrics.stringWidth(title) > 130) {
                        while (!title.isEmpty() && metrics.stringWidth(title + "…") > 130) {
                            title = title.substring(0, title.length() - 1);
                        }
                        title += "…";
                    }
                    label.drawString(title, 0, 21);
                    label.dispose();
                    g.setColor(new Color(80, 157, 202));
                    for (int at : track.keys.keySet()) {
                        int x = x(at);
                        g.fillPolygon(new int[] { x, x + 5, x, x - 5 }, new int[] { y + 9, y + 15, y + 21, y + 15 }, 4);
                    }
                }
                g.setColor(new Color(230, 131, 62));
                int at = x((Integer) cursor.getValue());
                g.drawLine(at, 0, at, getHeight());
            } finally {
                g.dispose();
            }
        }
    }
}
