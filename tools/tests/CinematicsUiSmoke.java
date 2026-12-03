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
