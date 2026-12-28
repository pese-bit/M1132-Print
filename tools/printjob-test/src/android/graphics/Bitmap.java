package android.graphics;
public class Bitmap {
 public enum Config { ARGB_8888 }
 public static Bitmap createBitmap(int w,int h,Config c) { return new Bitmap(); }
 public void eraseColor(int c) {} public void getPixels(int[] p,int o,int s,int x,int y,int w,int h) {} public void recycle() {}
}
