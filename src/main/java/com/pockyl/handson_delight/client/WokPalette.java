package com.pockyl.handson_delight.client;

import net.minecraft.world.item.ItemStack;
import com.pockyl.diegesis.api.client.NodeView;
import java.util.*;

public final class WokPalette {
    private final PanOil oil = new PanOil();
    public void attach(NodeView node) { node.setPainter(oil); }
    public void film(float[][] places, float size) { if (places.length > 0) oil.lay(places, Math.min(size, places.length == 1 ? 7.5F : 4.1F)); }
    public void heat(float dt, boolean active) { oil.frame(dt, active); }

    // Mask the original icon without changing its UV coordinates. ItemVoxels
    // extrudes the surviving pixels, including the freshly cut side faces.
    public static void plate(NodeView[] nodes,ItemStack[] ingredients,ItemStack meal){
        var icons=new ArrayList<ItemVoxels.Icon>();
        for(var stack:ingredients)if(!stack.isEmpty())ItemVoxels.icon(stack).ifPresent(icons::add);
        if(icons.isEmpty())ItemVoxels.icon(meal).ifPresent(icons::add);
        for(int i=0;i<nodes.length;i++){
            NodeView node=nodes[i];
            node.setVisible(false);
            if(icons.isEmpty())continue;
            var icon=icons.get(i%icons.size());
            int w=icon.width(),h=icon.height();
            int seed=(i*97+23)%(w*h);
            for(int k=0;k<w*h&&!icon.solid()[seed];k++) seed=(seed+1)%(w*h);
            if(!icon.solid()[seed])continue;
            int cx=seed%w,cz=seed/w;
            boolean[] mask=new boolean[w*h];
            int rx=Math.max(1,w/5),rz=Math.max(1,h/6);
            for(int z=Math.max(0,cz-rz);z<=Math.min(h-1,cz+rz);z++)
                for(int x=Math.max(0,cx-rx);x<=Math.min(w-1,cx+rx);x++)
                    mask[z*w+x]=icon.solid(x,z);
            var cut=new ItemVoxels.Icon(icon.sprite(),w,h,mask,icon.colors());
            node.setShape(ItemVoxels.build(cut,3.2F,List.of(),0),icon.sprite());
            float angle=i*2.39996F,r=4.0F*(float)Math.sqrt((i+.5F)/nodes.length);
            float yaw=(i*73)%360, theta=(float)Math.toRadians(yaw);
            float pixel=3.2F/Math.max(w,h);
            float ox=(w*.5F-cx-.5F)*pixel, oz=(h*.5F-cz-.5F)*pixel;
            float x=(float)(r*Math.cos(angle)-ox*Math.cos(theta)-oz*Math.sin(theta));
            float z=(float)(r*Math.sin(angle)+ox*Math.sin(theta)-oz*Math.cos(theta));
            node.moveTo(8+x,1.45F+(4-r)*.45F+(i%3)*.085F,8+z,0);
            node.rotateTo((i%5-2)*5,yaw,(i%3-1)*7,0);
            node.setVisible(true);
        }
    }
}
