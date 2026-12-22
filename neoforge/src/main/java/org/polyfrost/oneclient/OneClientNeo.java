package org.polyfrost.oneclient;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.ModListScreen;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value="oneclientneo", dist=Dist.CLIENT)
public final class OneClientNeo {
    public OneClientNeo() {
        NeoForge.EVENT_BUS.addListener(OneClientNeo::opening);
    }

    private static void opening(ScreenEvent.Opening event) {
        if (event.getNewScreen() instanceof TitleScreen title && title.getClass()==TitleScreen.class)
            event.setNewScreen(new Menu());
    }

    private static final class Menu extends Screen {
        private static final ResourceLocation LOGO =
            ResourceLocation.fromNamespaceAndPath("oneclientneo","textures/logo.png");
        Menu() {
            super(Component.literal("OneClient Neo"));
        }
        @Override public boolean shouldCloseOnEsc() { return false; }
        private void button(int x,int y,int w,String name,Runnable action) {
            addRenderableWidget(Button.builder(Component.literal(name), b -> action.run())
                .bounds(x,y,w,20).build());
        }
        @Override protected void init() {
            int x=width/2-104, y=height/2-40;
            button(x,y,208,"Singleplayer",()->minecraft.setScreen(new SelectWorldScreen(this)));
            button(x,y+24,208,"Multiplayer",()->{
                if (!minecraft.allowsMultiplayer()) {
                    minecraft.setScreen(new Vanilla());
                    return;
                }
                minecraft.setScreen(minecraft.options.skipMultiplayerWarning
                    ? new JoinMultiplayerScreen(this) : new SafetyScreen(this));
            });
            button(x,y+48,102,"Settings",()->minecraft.setScreen(new OptionsScreen(this,minecraft.options)));
            button(x+106,y+48,102,"Mods",()->minecraft.setScreen(new ModListScreen(this)));
            button(x,y+72,208,"Check mod updates",()->minecraft.setScreen(new ConfirmScreen(ok->{
                minecraft.setScreen(this);
                if (ok) scan();
            },Component.literal("Check Modrinth?"),Component.literal(
                "Send mod file hashes to Modrinth to look for NeoForge updates? No files will be changed."))));
            button(x,y+96,132,"Vanilla menu",()->minecraft.setScreen(new Vanilla()));
            button(x+136,y+96,72,"Quit",minecraft::stop);
        }
        private void scan() {
            var client=minecraft;
            Screen progress=new GenericMessageScreen(Component.literal("Checking installed mods…"));
            client.setScreen(progress);
            CompletableFuture.supplyAsync(()->{
                try (var files=Files.list(FMLPaths.MODSDIR.get())) {
                    var jars=new ArrayList<UserModUpdater.Jar>();
                    for (Path p:files.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)
                            && f.toString().endsWith(".jar")).toList())
                        jars.add(new UserModUpdater.Jar(p.getFileName().toString(),UserModUpdater.sha1(p)));
                    return new UserModUpdater().check(jars,"1.21.1",Map.of(),List.of(),UserModUpdater.CHECK_BUDGET);
                } catch (Exception e) { return null; }
            }).whenComplete((result,error)->client.execute(()->{
                if (client.screen!=progress) return;
                var pages=new ArrayList<String>();
                if (result==null || !result.reached()) pages.add("Check failed. Try again later.");
                else for (var u:result.updates()) pages.add(u.name()+"  "+u.fromVersion()+" → "+u.toVersion());
                if (pages.isEmpty()) pages.add("No updates found for recognized mods.");
                showPage(pages,0);
            }));
        }
        private void showPage(List<String> pages,int i) {
            boolean more=i+1<pages.size();
            minecraft.setScreen(new ConfirmScreen(next->{
                if (next && more) showPage(pages,i+1);
                else minecraft.setScreen(this);
            },Component.literal("Modrinth • "+(i+1)+" / "+pages.size()),Component.literal(pages.get(i)),
                Component.literal(more?"Next":"Done"),Component.literal("Back to menu")));
        }
        @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {
            int x=width/2,y=height/2;
            renderPanorama(g,tick);
            g.fillGradient(0,0,width,height,0x99091429,0xe0060a13);
            g.fill(x-116,y-96,x+116,y+87,0xad101627);
            g.fill(x-116,y-96,x+116,y-94,0xff91adff);
            g.blit(LOGO,x-65,y-83,32,32,0,0,144,144,144,144);
            g.pose().pushPose();
            g.pose().translate(x-27,y-74,0);
            g.pose().scale(1.6f,1.6f,1);
            g.drawString(font,"ONECLIENT",0,0,0xffffff);
            g.pose().popPose();
            g.drawCenteredString(font,"NeoForge  •  1.21.1  •  Unofficial",x,y+94,0xb8caff);
        }
    }
    private static final class Vanilla extends TitleScreen {}
}
