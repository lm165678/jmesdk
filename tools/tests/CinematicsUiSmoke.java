package com.jme3.gde.cinematics;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Native Swing/timeline/icon check without launching the SDK. */
public final class CinematicsUiSmoke {
    private static Object field(Object owner,String name) throws Exception {
        Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(owner);
    }
    private static Object call(Object owner,String name,Class<?>[] types,Object... values) throws Exception {
        Method method=owner.getClass().getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(owner,values);
    }
    public static void main(String[] args) throws Exception {
        Path root=Path.of(args[0]);Files.createDirectories(root);
        SwingUtilities.invokeAndWait(()->{
            JFrame window=new JFrame("Cinematics acceptance fixture");
            try {
                UIManager.setLookAndFeel(new com.formdev.flatlaf.FlatDarkLaf());
                MovieEditorPanel panel=new MovieEditorPanel();
                MovieSequence movie=new MovieSequence();movie.source="Scenes/Example.j3o";movie.frames=120;
                MovieSequence.Track camera=new MovieSequence.Track("Camera — establishing shot",MovieSequence.Kind.CAMERA,".","");
                camera.put(new MovieSequence.Key(0,new float[]{0,0,-5,0,0,0,1,.1f,100,0,45},""));
                camera.put(new MovieSequence.Key(72,new float[]{2,1,-5,0,0,0,1,.1f,100,0,50},"CUT"));movie.tracks.add(camera);
                MovieSequence.Track actor=new MovieSequence.Track("Actor movement",MovieSequence.Kind.TRANSFORM,"./0:Actor","");
                actor.put(new MovieSequence.Key(0,new float[]{0,0,0,0,0,0,1,1,1,1},""));
                actor.put(new MovieSequence.Key(96,new float[]{2,0,0,0,0,0,1,1,1,1},""));movie.tracks.add(actor);
                Field data=MovieEditorPanel.class.getDeclaredField("movie");data.setAccessible(true);data.set(panel,movie);
                call(panel,"refresh",new Class[0]);
                window.add(panel);window.setSize(1100,760);window.setLocation(40,40);window.setVisible(true);window.validate();
                JPanel timeline=(JPanel)field(panel,"timeline");
                timeline.dispatchEvent(new MouseEvent(timeline,MouseEvent.MOUSE_PRESSED,0,InputEvent.BUTTON1_DOWN_MASK,150,49,1,false,MouseEvent.BUTTON1));
                timeline.dispatchEvent(new MouseEvent(timeline,MouseEvent.MOUSE_DRAGGED,1,InputEvent.BUTTON1_DOWN_MASK,162,49,0,false,MouseEvent.BUTTON1));
                timeline.dispatchEvent(new MouseEvent(timeline,MouseEvent.MOUSE_RELEASED,2,0,162,49,1,false,MouseEvent.BUTTON1));
                if(!movie.tracks.get(0).keys.containsKey(2)){throw new AssertionError("Key dragging");}
                call(panel,"history",new Class[]{Deque.class,Deque.class},field(panel,"undo"),field(panel,"redo"));
                MovieSequence restored=(MovieSequence)field(panel,"movie");
                if(!restored.tracks.get(0).keys.containsKey(0)){throw new AssertionError("Undo key dragging");}
                call(panel,"history",new Class[]{Deque.class,Deque.class},field(panel,"redo"),field(panel,"undo"));
                restored=(MovieSequence)field(panel,"movie");
                if(!restored.tracks.get(0).keys.containsKey(2)){throw new AssertionError("Redo key dragging");}
                MovieKeyEditor editor=new MovieKeyEditor(MovieSequence.Kind.CAMERA,camera.keys.firstEntry().getValue(),120,new String[0]);
                MovieSequence.Key key=editor.key();
                if(Math.abs(key.values[10]-45)>.001){throw new AssertionError("Friendly FOV editor");}
                var route = CinematicsPathSmoke.route(MoviePath.CAMERA);
                route.path.points.add(new MoviePath.Point(new com.jme3.math.Vector3f(1, 2, 3)));
                route.path.points.add(new MoviePath.Point(new com.jme3.math.Vector3f(4, 5, 6)));
                restored.tracks.add(route);
                call(panel, "refresh", new Class[0]);
                ((JList<?>) field(panel, "list")).setSelectedIndex(2);
                PathEditor paths = (PathEditor) field(panel, "paths");
                JComboBox<String> targets = new JComboBox<>();
                JTextField search = PathEditor.targetFilter(java.util.List.of(".", "./0:Terrain", "./1:Jaime"), targets);
                search.setText("jaime");
                if (targets.getItemCount() != 1 || !"./1:Jaime".equals(targets.getSelectedItem())) {
                    throw new AssertionError("Find nested scene target");
                }
                search.setText("");
                if (targets.getItemCount() != 3 || !"./1:Jaime".equals(targets.getSelectedItem())) {
                    throw new AssertionError("Keep the filtered target after clearing search");
                }
                ((JTabbedPane) field(panel, "bottom")).setSelectedComponent(paths);
                JTable points = (JTable) field(paths, "table");
                points.setRowSelectionInterval(0, 0);
                call(paths, "move", new Class[]{int.class}, 1);
                if (route.path.points.get(0).position().x != 4 || points.getSelectedRow() != 1) {
                    throw new AssertionError("Reorder path point");
                }
                call(paths, "delete", new Class[0]);
                if (points.getRowCount() != 1) {
                    throw new AssertionError("Remove selected path point");
                }
                call(panel, "history", new Class[]{Deque.class, Deque.class}, field(panel, "undo"), field(panel, "redo"));
                if (points.getRowCount() != 2) {
                    throw new AssertionError("Undo path edit");
                }
                call(panel, "history", new Class[]{Deque.class, Deque.class}, field(panel, "redo"), field(panel, "undo"));
                if (points.getRowCount() != 1) {
                    throw new AssertionError("Redo path edit");
                }
                var progress = new MovieKeyEditor(MovieSequence.Kind.PATH,
                        new MovieSequence.Key(8, new float[]{.375f}, "EASE_IN"), 120, new String[0]);
                if (progress.key().values[0] != .375f || !"EASE_IN".equals(progress.key().text)) {
                    throw new AssertionError("Percent and ease editor");
                }
                System.out.println("MOVIE_PATH_SWING_HISTORY_PASS");
                BufferedImage screenshot=new BufferedImage(window.getWidth(),window.getHeight(),BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics=screenshot.createGraphics();window.paint(graphics);graphics.dispose();ImageIO.write(screenshot,"png",root.resolve("editor.png").toFile());
                for(int scale:new int[]{1,2}){
                    BufferedImage icon=new BufferedImage(16*scale,16*scale,BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g=icon.createGraphics();g.scale(scale,scale);new MovieIcon("movie").paintIcon(panel,g,0,0);g.dispose();
                    ImageIO.write(icon,"png",root.resolve(scale==1?"movie16.png":"movie16@2x.png").toFile());
                }
                panel.close();
                System.out.println("MOVIE_NATIVE_UI_DRAG_UNDO_ICON_PASS");
            } catch(Exception failure){throw new RuntimeException(failure);}finally{window.dispose();}
        });
        System.exit(0);
    }
}
