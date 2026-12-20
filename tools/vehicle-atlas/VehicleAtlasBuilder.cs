using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;

// Registers the supplied 4x5 contact sheets, resamples once and exports local
// replacement patches. The right half of each patch PNG is its coverage mask.
public static class VehicleAtlasBuilder
{
    const int W = 640, H = 320, Scale = 2, OW = W * Scale, OH = H * Scale;
    static int[] Pixels(Bitmap b)
    {
        var result = new int[b.Width * b.Height];
        var data = b.LockBits(new Rectangle(0, 0, b.Width, b.Height), ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
        for (int y = 0; y < b.Height; y++) Marshal.Copy(IntPtr.Add(data.Scan0, y * data.Stride), result, y * b.Width, b.Width);
        b.UnlockBits(data);
        return result;
    }
    static Bitmap BitmapOf(int[] pixels, int width, int height)
    {
        var b = new Bitmap(width, height, PixelFormat.Format32bppArgb);
        var data = b.LockBits(new Rectangle(0, 0, width, height), ImageLockMode.WriteOnly, PixelFormat.Format32bppArgb);
        for (int y = 0; y < height; y++) Marshal.Copy(pixels, y * width, IntPtr.Add(data.Scan0, y * data.Stride), width);
        b.UnlockBits(data);
        return b;
    }
    static int A(int c) { return (int)((uint)c >> 24); }
    static int R(int c) { return (c >> 16) & 255; }
    static int G(int c) { return (c >> 8) & 255; }
    static int B(int c) { return c & 255; }
    static int Pack(int a, int r, int g, int b) { return (a << 24) | (r << 16) | (g << 8) | b; }
    static int Clamp(double v) { return Math.Max(0, Math.Min(255, (int)Math.Round(v))); }
    static double Smooth(double t) { t = Math.Max(0, Math.Min(1, t)); return t * t * (3 - 2 * t); }
    static int Blend(int old, int next, int weight)
    {
        if (weight == 255) return next;
        if (weight == 0) return old;
        int o = A(old) * (255 - weight), n = A(next) * weight, sum = o + n;
        if (sum == 0) return 0;
        return Pack((sum + 127) / 255, (R(old) * o + R(next) * n + sum / 2) / sum,
            (G(old) * o + G(next) * n + sum / 2) / sum, (B(old) * o + B(next) * n + sum / 2) / sum);
    }
    static int[] Upscale(int[] input)
    {
        using (var src = BitmapOf(input, W, H))
        using (var dst = new Bitmap(OW, OH, PixelFormat.Format32bppArgb))
        using (var g = Graphics.FromImage(dst))
        using (var attr = new ImageAttributes())
        {
            g.CompositingMode = CompositingMode.SourceCopy;
            g.InterpolationMode = InterpolationMode.HighQualityBicubic;
            g.PixelOffsetMode = PixelOffsetMode.Half;
            attr.SetWrapMode(WrapMode.TileFlipXY);
            g.DrawImage(src, new Rectangle(0, 0, OW, OH), 0, 0, W, H, GraphicsUnit.Pixel, attr);
            var raw = Pixels(dst);
            var result = (int[])raw.Clone();
            for (int y = 0; y < OH; y++)
            for (int x = 0; x < OW; x++)
            {
                int i = y * OW + x, c = raw[i];
                int edge = Math.Min(Math.Min(x, OW - 1 - x), Math.Min(y, OH - 1 - y));
                int alpha = Clamp(A(c) * Smooth(edge / 22.0));
                if (alpha == 0) { result[i] = 0; continue; }
                // Modest luminance sharpening only on solid interior pixels.
                if (x > 0 && x < OW - 1 && y > 0 && y < OH - 1 && A(c) > 245 &&
                    A(raw[i-1]) > 245 && A(raw[i+1]) > 245 && A(raw[i-OW]) > 245 && A(raw[i+OW]) > 245)
                {
                    int l = raw[i-1], r = raw[i+1], t = raw[i-OW], b = raw[i+OW];
                    double delta = (R(c)*0.299 + G(c)*0.587 + B(c)*0.114) -
                        ((R(l)+R(r)+R(t)+R(b))*0.299+(G(l)+G(r)+G(t)+G(b))*0.587+(B(l)+B(r)+B(t)+B(b))*0.114)/4;
                    delta = Math.Max(-9, Math.Min(9, delta * 0.6));
                    result[i] = Pack(alpha, Clamp(R(c)+delta), Clamp(G(c)+delta), Clamp(B(c)+delta));
                }
                else result[i] = Pack(alpha, R(c), G(c), B(c));
            }
            return result;
        }
    }
    static int[] Cell(Bitmap b, int index)
    {
        using (var cell = b.Clone(new Rectangle(index % 4 * W, index / 4 * H, W, H), PixelFormat.Format32bppArgb))
            return Pixels(cell);
    }
    static int[] Register(int[] master, int[] frame, bool front, int index)
    {
        if (index == 0) return frame;
        Rectangle[] anchors = front ? new[] {new Rectangle(135, 174, 85, 32), new Rectangle(503, 173, 25, 52)}
            : new[] {new Rectangle(137, 170, 45, 50), new Rectangle(452, 170, 42, 48)};
        double best = double.MaxValue; int bx = 0, by = 0;
        for (int dy = -9; dy <= 14; dy++)
        for (int dx = -8; dx <= 8; dx++)
        {
            double cost = 0;
            foreach (var a in anchors)
            for (int y = a.Top; y < a.Bottom; y += 3)
            for (int x = a.Left; x < a.Right; x += 3)
            {
                int c = master[y*W+x], d = frame[(y+dy)*W+x+dx];
                cost += Math.Abs(R(c)-R(d)) + Math.Abs(G(c)-G(d)) + Math.Abs(B(c)-B(d)) + Math.Abs(A(c)-A(d));
            }
            if (cost < best) { best = cost; bx = dx; by = dy; }
        }
        Console.WriteLine((front ? "front " : "side ") + (char)('A'+index/4) + (index%4+1) + ": source offset " + bx + "," + by);
        var result = new int[W*H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++)
            if (x+bx >= 0 && x+bx < W && y+by >= 0 && y+by < H) result[y*W+x] = frame[(y+by)*W+x+bx];
        return result;
    }
    static PointF[] Poly(params int[] xy)
    {
        var result = new PointF[xy.Length/2];
        for (int i=0; i<result.Length; i++) result[i] = new PointF(xy[i*2]*Scale,xy[i*2+1]*Scale);
        return result;
    }
    static bool Inside(PointF[] p, double x, double y)
    {
        bool inside=false;
        for(int i=0,j=p.Length-1;i<p.Length;j=i++)
            if ((p[i].Y>y)!=(p[j].Y>y) && x < (p[j].X-p[i].X)*(y-p[i].Y)/(p[j].Y-p[i].Y)+p[i].X) inside=!inside;
        return inside;
    }
    static double Distance(PointF[] p,double x,double y)
    {
        double min=double.MaxValue;
        for(int i=0,j=p.Length-1;i<p.Length;j=i++)
        {
            double dx=p[i].X-p[j].X,dy=p[i].Y-p[j].Y;
            double t=Math.Max(0,Math.Min(1,((x-p[j].X)*dx+(y-p[j].Y)*dy)/(dx*dx+dy*dy)));
            double a=x-p[j].X-t*dx,b=y-p[j].Y-t*dy;
            min=Math.Min(min,Math.Sqrt(a*a+b*b));
        }
        return min;
    }
    class Patch
    {
        public string Name; public int X,Y,Width,Height; public int[] Target; public byte[] Mask;
        public void Apply(int[] dest)
        {
            for(int y=0;y<Height;y++) for(int x=0;x<Width;x++) {
                int i=y*Width+x,d=(Y+y)*OW+X+x;
                dest[d]=Blend(dest[d],Target[i],Mask[i]);
            }
        }
        public void Save(string dir, StreamWriter manifest)
        {
            int[] packed=new int[Width*2*Height];
            for(int y=0;y<Height;y++) for(int x=0;x<Width;x++) {
                int i=y*Width+x,d=y*Width*2+x,m=Mask[i];
                packed[d]=m==0?0:Target[i];
                packed[d+Width]=Pack(255,m,m,m);
            }
            using(var b=BitmapOf(packed,Width*2,Height)) b.Save(Path.Combine(dir,Name+".png"),ImageFormat.Png);
            manifest.WriteLine(Name+","+X+","+Y);
        }
    }
    static Patch Make(string name, int[] target, PointF[][] polygons, double feather, double strength)
    {
        int l=OW,t=OH,r=0,b=0;
        foreach(var p in polygons) foreach(var v in p) {l=Math.Min(l,(int)v.X);t=Math.Min(t,(int)v.Y);r=Math.Max(r,(int)v.X);b=Math.Max(b,(int)v.Y);}
        l=Math.Max(l,0);t=Math.Max(t,0);r=Math.Min(r+1,OW);b=Math.Min(b+1,OH);
        var patch=new Patch{Name=name,X=l,Y=t,Width=r-l,Height=b-t,Target=new int[(r-l)*(b-t)],Mask=new byte[(r-l)*(b-t)]};
        for(int y=t;y<b;y++)for(int x=l;x<r;x++){
            double m=0;
            foreach(var p in polygons)if(Inside(p,x+.5,y+.5)) m=Math.Max(m,Smooth(Distance(p,x+.5,y+.5)/(feather*Scale)));
            int i=(y-t)*patch.Width+x-l;patch.Mask[i]=(byte)Clamp(255*m*strength);patch.Target[i]=target[y*OW+x];
        }
        return patch;
    }
    static void Add(List<Patch> list,string name,int[] target,double fade,double strength,params PointF[][] p)
    { list.Add(Make(name,target,p,fade,strength)); }
    static void Front(List<Patch> p,int[][] f)
    {
        var nearLamp=Poly(229,161,319,148,331,159,316,183,290,199,236,205,225,192);
        var farLamp=Poly(95,150,129,145,137,161,136,195,112,198,93,185);
        var mirror=Poly(394,102,440,103,450,125,440,141,394,139);
        var rearLamp=Poly(523,119,552,126,559,151,549,160,526,146);
        var lightFloor=Poly(40,251,226,250,284,273,268,310,64,310);
        Add(p,"position",f[2],3,.45,nearLamp,farLamp);
        Add(p,"rear_position",f[1],3,.65,rearLamp);
        Add(p,"drl",f[2],3,1,nearLamp,farLamp);
        Add(p,"low",f[3],3,1,nearLamp,farLamp);
        Add(p,"low_floor",f[3],12,.55,lightFloor);
        Add(p,"high",f[4],3,1,nearLamp,farLamp);
        Add(p,"high_floor",f[4],12,.75,lightFloor);
        // B3 has the near lamp and near mirror erroneously on. Use that usable
        // near light, and isolate the far lamp out of the hazard frame B4.
        Add(p,"turn_left",f[6],2,1,Poly(280,161,319,148,331,159,316,183,300,189,284,183));
        Add(p,"turn_rear",f[6],2,1,rearLamp);
        Add(p,"turn_mirror",f[6],2,1,mirror);
        Add(p,"turn_mirror_open",f[9],2,1,Poly(407,107,451,109,457,133,407,140));
        Add(p,"turn_right",f[7],2,1,Poly(99,151,121,147,132,161,132,194,115,198,98,185));
        Add(p,"trunk",f[11],5,1,Poly(367,32,534,24,551,58,546,109,516,132,382,76));
        Add(p,"passenger",f[10],4,1,Poly(118,71,219,66,235,118,219,137,135,156,117,148));
        Add(p,"driver",f[8],5,1,Poly(377,96,460,75,579,66,590,162,570,234,510,252,385,257,379,189),
            Poly(385,239,573,230,601,293,568,313,400,310));
        Add(p,"hood",f[12],5,1,Poly(87,13,258,5,367,62,388,117,332,153,242,179,128,168,91,145));
        Add(p,"cabin",f[14],4,1,Poly(214,91,273,63,402,52,457,72,506,115,391,140,263,129));
        Add(p,"mirrors_folded",f[13],3,1,mirror,Poly(201,101,231,102,234,121,201,125));
        var wheel=Poly(307,165,356,155,384,164,397,195,390,267,374,284,318,285,306,265);
        Add(p,"steer_left_small",f[16],4,1,wheel);
        Add(p,"steer_left_large",f[17],4,1,wheel);
        Add(p,"steer_right_small",f[18],4,1,wheel);
        Add(p,"steer_right_large",f[19],4,1,wheel);
    }
    static void Side(List<Patch> p,int[][] f)
    {
        var frontLamp=Poly(65,145,112,135,130,144,116,163,71,175,62,162);
        var mirror=Poly(241,105,279,105,286,125,274,137,240,133);
        var tail=Poly(522,129,568,128,588,139,588,162,557,172,522,156);
        Add(p,"position",f[1],3,.65,frontLamp,tail);
        Add(p,"drl",f[2],3,1,frontLamp);
        Add(p,"low",f[3],3,1,frontLamp);
        Add(p,"high",f[4],3,1,frontLamp);
        Add(p,"turn_left",f[5],2,1,frontLamp);
        Add(p,"turn_rear",f[5],2,1,Poly(530,132,570,132,587,140,586,151,563,151,532,144));
        Add(p,"turn_mirror",f[5],2,1,mirror);
        Add(p,"trunk",f[11],5,1,Poly(473,42,571,44,580,80,547,133,502,129,480,100));
        Add(p,"driver",f[8],5,1,Poly(211,82,388,77,404,138,402,217,367,233,212,230,213,122),
            Poly(202,215,414,218,429,292,395,308,214,306));
        Add(p,"hood",f[12],5,1,Poly(56,22,114,10,224,91,235,137,133,153,60,159));
        Add(p,"cabin",f[17],4,1,Poly(220,107,274,76,365,69,447,86,487,126,372,136,238,135));
        Add(p,"mirrors_folded",f[16],3,1,mirror);
        Add(p,"brake",f[13],3,1,tail);
        Add(p,"reverse",f[14],3,1,Poly(537,140,581,140,588,153,581,168,538,158));
        Add(p,"rear_fog",f[15],3,1,tail);
        Add(p,"brake_reverse",f[19],3,1,tail);
    }
    public static void Build(string input, string output, bool front)
    {
        Directory.CreateDirectory(output);
        int[][] frames=new int[20][];
        using(var b=new Bitmap(input))
        {
            if(b.Width!=W*4||b.Height!=H*5)throw new ArgumentException("Expected 2560x1600 atlas");
            int[] master=Cell(b,0);
            for(int i=0;i<20;i++) frames[i]=Upscale(Register(master,Cell(b,i),front,i));
        }
        using(var baseImage=BitmapOf(frames[0],OW,OH))baseImage.Save(Path.Combine(output,"base.png"),ImageFormat.Png);
        var patches=new List<Patch>(); if(front)Front(patches,frames);else Side(patches,frames);
        using(var manifest=new StreamWriter(Path.Combine(output,"patches.csv")))
            foreach(var p in patches)p.Save(output,manifest);
        int[] preview=(int[])frames[0].Clone();
        foreach(string name in front ? new[]{"trunk","passenger","driver","steer_left_large","low","low_floor","turn_left","turn_right","turn_mirror_open"} :
            new[]{"trunk","driver","low","brake_reverse","turn_left","turn_rear"})
            patches.Find(p=>p.Name==name).Apply(preview);
        using(var b=BitmapOf(preview,OW,OH))
        using(var bg=new Bitmap(OW,OH))
        using(var g=Graphics.FromImage(bg))
        {g.Clear(Color.FromArgb(25,27,30));g.DrawImageUnscaled(b,0,0);bg.Save(Path.Combine(output,"combined-preview.png"),ImageFormat.Png);}
    }
}
