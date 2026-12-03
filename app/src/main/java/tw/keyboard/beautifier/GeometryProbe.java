package tw.keyboard.beautifier;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

final class GeometryProbe {
    private GeometryProbe(){}
    static String analyze(ContentResolver resolver,Uri uri) throws Exception{
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        try(InputStream in=resolver.openInputStream(uri)){BitmapFactory.decodeStream(in,null,options);}
        if(options.outWidth<100 || options.outHeight<80 || options.outWidth>12000 || options.outHeight>12000)
            return "圖片尺寸不適合，請裁切完整按鍵區。";
        float ratio=(float)options.outWidth/options.outHeight;
        if(ratio<1.0f || ratio>5.5f)return "圖片比例不符，請只裁切第一排至最後一排按鍵。";
        int sample=1;
        while(Math.max(options.outWidth,options.outHeight)/sample>1280)sample*=2;
        options.inJustDecodeBounds=false; options.inSampleSize=sample;
        Bitmap original;
        try(InputStream in=resolver.openInputStream(uri)){original=BitmapFactory.decodeStream(in,null,options);}
        if(original==null)return "無法解碼圖片。";
        Bitmap bitmap=original;
        try{
            int w=Math.min(640,original.getWidth());
            int h=Math.max(1,Math.round(original.getHeight()*(w/(float)original.getWidth())));
            bitmap=Bitmap.createScaledBitmap(original,w,h,true);
            return count(bitmap);
        }finally{
            if(bitmap!=original)bitmap.recycle();
            original.recycle();
        }
    }
    // Called only with an explicitly selected, scoped test keyboard image.
    static int layoutType(String report){
        if(report.startsWith("離線辨識：疑似標準中文注音"))return 1;
        if(report.startsWith("離線辨識：疑似標準英文 QWERTY"))return 2;
        return 0;
    }
    static String analyzeWindow(Bitmap bitmap,boolean inner){
        int w=bitmap.getWidth(),h=bitmap.getHeight();
        int top=Math.round(h*(inner?.205f:.17f));
        int bottom=Math.round(h*(inner?.85f:.855f));
        if(w<100 || bottom-top<80)return "鍵盤視窗尺寸不符";
        Bitmap cut=null,scaled=null;
        try{
            cut=Bitmap.createBitmap(bitmap,0,top,w,bottom-top);
            int sw=Math.min(w,640);
            scaled=Bitmap.createScaledBitmap(cut,sw,Math.max(1,Math.round(cut.getHeight()*(sw/(float)w))),true);
            return count(scaled);
        }finally{
            if(scaled!=null && scaled!=cut && scaled!=bitmap)scaled.recycle();
            if(cut!=null && cut!=bitmap)cut.recycle();
        }
    }
    private static String count(Bitmap b){
        int w=b.getWidth(),h=b.getHeight(),size=w*h;
        int[] pixels=new int[size];b.getPixels(pixels,0,w,0,0,w,h);
        byte[] mask=new byte[size];
        for(int i=0;i<size;i++){
            int p=pixels[i],r=(p>>>16)&255,g=(p>>>8)&255,bl=p&255;
            if(((r*77+g*150+bl*29)>>8)>=240)mask[i]=1;
        }
        Arrays.fill(pixels,0);
        int[] queue=new int[size];
        ArrayList<float[]> boxes=new ArrayList<>();
        for(int i=0;i<size;i++){
            if(mask[i]!=1)continue;
            int a=0,z=0;queue[z++]=i;mask[i]=0;
            int x0=w,x1=0,y0=h,y1=0;
            while(a<z){
                int p=queue[a++],x=p%w,y=p/w;
                x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);
                if(x>0 && mask[p-1]==1){mask[p-1]=0;queue[z++]=p-1;}
                if(x+1<w && mask[p+1]==1){mask[p+1]=0;queue[z++]=p+1;}
                if(y>0 && mask[p-w]==1){mask[p-w]=0;queue[z++]=p-w;}
                if(y+1<h && mask[p+w]==1){mask[p+w]=0;queue[z++]=p+w;}
            }
            int bw=x1-x0+1,bh=y1-y0+1;
            if(bw>=w*.05f && bw<w*.5f && bh>=h*.09f && bh<h*.36f && z>bw*bh*.55f)
                boxes.add(new float[]{(y0+y1)/2f,bw,bh});
        }
        boxes.sort(Comparator.comparingDouble(a->a[0]));
        ArrayList<float[]> rows=new ArrayList<>();
        for(float[] box:boxes){
            float[] last=rows.isEmpty()?null:rows.get(rows.size()-1);
            if(last==null || Math.abs(box[0]-last[0])>h*.05f)rows.add(new float[]{box[0],1});
            else last[1]++;
        }
        int[] counts=new int[rows.size()];
        for(int i=0;i<counts.length;i++)counts[i]=(int)rows.get(i)[1];
        String candidate="未知布局（保留整體外框）";
        if(counts.length==5 && counts[0]==10 && counts[1]==10 && counts[2]==10 && counts[3]==10 && counts[4]==3)
            candidate="疑似標準中文注音";
        else if(counts.length==4 && counts[0]==10 && counts[1]==9 && counts[2]==7 && counts[3]==2)
            candidate="疑似標準英文 QWERTY";
        return "離線辨識："+candidate+"\n白色按鍵區域："+boxes.size()+"\n各列白鍵數："+Arrays.toString(counts)+"\n注意：不計灰色功能鍵，僅形狀估算，不辨識文字；結果不會自動套用個別外框。";
    }
}
