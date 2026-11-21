package Columbina.Hyposelenia;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Anonymous, bounded image requests; no WebView, cookies, credentials or arbitrary redirects. */
final class LauncherImages implements LauncherView.Images {
    private static final int LIMIT=8*1024*1024;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService pool=Executors.newFixedThreadPool(2);
    private final Map<String,List<WeakReference<ImageView>>> pending=new HashMap<>();
    private final LruCache<String,Bitmap> memory=new LruCache<String,Bitmap>(16*1024*1024){
        @Override protected int sizeOf(String key,Bitmap b){return b.getAllocationByteCount();}
    };
    private final File directory;
    private volatile boolean closed;
    LauncherImages(Context c){directory=new File(c.getCacheDir(),"launcher-public-images");}
    @Override public void load(ImageView view,String url){
        view.setTag("image:"+url);
        if(closed||!HubApi.officialUrl(url))return;
        Bitmap cached=memory.get(url);if(cached!=null){view.setImageBitmap(cached);return;}
        synchronized(pending){
            if(pending.containsKey(url)){pending.get(url).add(new WeakReference<>(view));return;}
            // Prevent unbounded network queues for very long announcement or reward lists.
            if(pending.size()>=48)return;
            List<WeakReference<ImageView>> targets=new ArrayList<>();targets.add(new WeakReference<>(view));pending.put(url,targets);
        }
        pool.execute(()->{
            Bitmap bitmap=null;
            try{
                File file=new File(directory,HubApi.digest(url)+".image");
                byte[] bytes=null;
                if(file.isFile()&&file.length()<=LIMIT)
                    try(FileInputStream in=new FileInputStream(file)){bytes=HubApi.read(in,LIMIT);}
                if(bytes==null)bytes=download(url);
                bitmap=decode(bytes);
                if(bitmap!=null&&!closed){
                    memory.put(url,bitmap);
                    if(!file.isFile()&&(directory.mkdirs()||directory.isDirectory())){
                        // Only this dedicated, disposable public-image cache is pruned.
                        prune();
                        try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);}
                    }
                }
            }catch(Exception|OutOfMemoryError ignored){/* Keep the native placeholder. */}
            Bitmap result=bitmap;
            main.post(()->{
                List<WeakReference<ImageView>> targets;
                synchronized(pending){targets=pending.remove(url);}
                if(closed||targets==null||result==null)return;
                for(WeakReference<ImageView> ref:targets){
                    ImageView target=ref.get();
                    if(target!=null&&("image:"+url).equals(target.getTag()))target.setImageBitmap(result);
                }
            });
        });
    }
    static Bitmap decode(byte[] data){
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,o);
        if(o.outWidth<=0||o.outHeight<=0||o.outWidth>16384||o.outHeight>16384)return null;
        o.inSampleSize=1;
        while(o.outWidth/o.inSampleSize>1920||o.outHeight/o.inSampleSize>1920)o.inSampleSize*=2;
        o.inJustDecodeBounds=false;o.inPreferredConfig=Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(data,0,data.length,o);
    }
    private static byte[] download(String url)throws Exception{
        if(!HubApi.officialUrl(url))throw new java.io.IOException("Unsupported image");
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(8000);c.setReadTimeout(10000);c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept","image/*");
        try{
            String mime=c.getContentType();
            if(c.getResponseCode()!=200||mime==null||!mime.startsWith("image/")||c.getContentLengthLong()>LIMIT)
                throw new java.io.IOException("Not an image");
            try(java.io.InputStream in=c.getInputStream()){return HubApi.read(in,LIMIT);}
        }finally{c.disconnect();}
    }
    private void prune(){
        File[] files=directory.listFiles((d,name)->name.matches("[a-f0-9]{32}\\.image"));
        if(files==null)return;
        java.util.Arrays.sort(files,java.util.Comparator.comparingLong(File::lastModified));
        long bytes=0;for(File f:files)bytes+=f.length();
        for(int i=0;i<files.length&&(bytes>24*1024*1024||files.length-i>=20);i++){
            long size=files[i].length();if(files[i].delete())bytes-=size;
        }
    }
    @Override public void close(){
        closed=true;pool.shutdownNow();main.removeCallbacksAndMessages(null);
        synchronized(pending){pending.clear();}memory.evictAll();
    }
}
