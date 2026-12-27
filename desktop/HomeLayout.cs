using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Windows.Forms;
using System.IO;

sealed partial class Home {
    static Color ColorOf(string css)=>ColorTranslator.FromHtml(css);
    readonly Color bg=ColorOf("#F2F6F3"),ink=ColorOf("#103E38"),secondary=ColorOf("#526A62"),bright=ColorOf("#BDF391"),
        mint=ColorOf("#DBEEE3"),green=ColorOf("#104B44");
    float scale;
    Button pause,share,sendFile,pasteKey;
    readonly Thumb[] thumbnails=new Thumb[Gallery.Limit];
    readonly ToolTip tips=new ToolTip{ShowAlways=true,InitialDelay=300,AutoPopDelay=9000};
    int Px(float value)=>(int)Math.Round(value*scale);
    Rectangle Rect(float x,float y,float w,float h)=>new Rectangle(Px(x),Px(y),Px(w),Px(h));
    Font Face(float size,bool bold=false)=>new Font("Microsoft YaHei UI",size*scale,bold?FontStyle.Bold:FontStyle.Regular,GraphicsUnit.Pixel);
    static string FormatSize(int n)=>n==0?"0 MB":n<1024*1024?Math.Ceiling(n/1024d).ToString("0")+" KB":(n/1048576d).ToString("0.0")+" MB";
    void LayOut(){
        using(var gc=CreateGraphics())scale=Math.Min(gc.DpiX/96f,Math.Min((Screen.PrimaryScreen.WorkingArea.Height-90)/626f,(Screen.PrimaryScreen.WorkingArea.Width-36)/520f));
        ClientSize=new Size(Px(520),Px(626));
        MakeButton("使用说明",413,19,83,32,Color.White,green,Help,"打开本机的拍贴使用说明",12);
        MakeButton("一键清空图片",351,215,145,41,bright,ink,()=>ClearPhotos(false),"仅移除拍贴图片历史和拍贴写入的当前剪贴板图片，不删除相册和文件。");
        for(int i=0;i<thumbnails.Length;i++){
            int j=i;
            var item=new Thumb(this,j){Bounds=Rect(24+(i%5)*96,271+(i/5)*90,88,83),Visible=false};
            item.Click+=(s,e)=>CopyOld(j);thumbnails[i]=item;Controls.Add(item);
        }
        share=MakeButton("发剪贴板到手机",24,459,175,46,green,Color.White,()=>Share(false),"只发送这一次复制的图片或文字");
        sendFile=MakeButton("发文件",209,459,117,46,green,Color.White,()=>Share(true),"选择一个文件发送到手机的「下载 / 拍贴」");
        pasteKey=MakeButton("定点粘贴  ·  关",336,459,160,46,Color.White,ink,ConfigurePaste,"为指定窗口粘贴下一张图片，需先连接手机。");
        pause=MakeButton("暂停接收",24,519,230,42,Color.White,ink,Toggle,"暂停与手机的连接，不删除历史");
        MakeButton("收起到托盘",265,519,231,42,Color.White,ink,Hide,"点任务栏右下角的拍贴图标可以再打开");
        SyncButtons();
    }
    void RefreshPhotos(){
        for(int i=0;i<thumbnails.Length;i++){
            var p=photos[i];var tile=thumbnails[i];
            tile.Visible=p!=null;
            string caption=p==null?"":Wire.Label(p.Kind)+"  "+p.At.ToString("HH:mm:ss")+"  ·  "+p.Size.Width+" × "+p.Size.Height+"  ·  点击重新复制";
            tile.AccessibleName=caption;tips.SetToolTip(tile,caption);tile.Invalidate();
        }
        SyncButtons();Invalidate();
    }
    void SyncButtons(){
        pause.Text=toggle.Text=link.Paused?"恢复接收":"暂停接收";
        pasteKey.Text=!paste.Enabled?"定点粘贴  ·  关":paste.Armed?"待粘贴  "+paste.Seconds+" 秒":"已开  ·  按快捷键";
        pasteKey.BackColor=paste.Enabled?bright:Color.White;
        share.BackColor=sendFile.BackColor=connected?green:mint;
        share.ForeColor=sendFile.ForeColor=connected?Color.White:ink;
        share.Text=sending?"正在传输…":"发剪贴板到手机";
    }
    Button MakeButton(string text,int x,int y,int w,int h,Color back,Color fore,Action action,string tip,int size=14){
        var b=new Button{Text=text,Font=Face(size,true),FlatStyle=FlatStyle.Flat,BackColor=back,ForeColor=fore,Bounds=Rect(x,y,w,h),Cursor=Cursors.Hand,UseVisualStyleBackColor=false};
        b.FlatAppearance.BorderSize=0;b.FlatAppearance.MouseOverBackColor=back==green?ColorOf("#1D6457"):ColorOf("#C5E7D4");
        b.FlatAppearance.MouseDownBackColor=back==green?ink:ColorOf("#ACDCC5");
        using(var path=Round(new Rectangle(0,0,b.Width,b.Height),Px(12)))b.Region=new Region(path);
        b.Click+=(s,e)=>action();tips.SetToolTip(b,tip);
        Controls.Add(b);return b;
    }
    static GraphicsPath Round(Rectangle r,int radius){
        int d=Math.Max(2,Math.Min(2*radius,Math.Min(r.Width,r.Height)));
        var p=new GraphicsPath();
        p.AddArc(r.X,r.Y,d,d,180,90);p.AddArc(r.Right-d,r.Y,d,d,270,90);
        p.AddArc(r.Right-d,r.Bottom-d,d,d,0,90);p.AddArc(r.X,r.Bottom-d,d,d,90,90);p.CloseFigure();return p;
    }
    void Fill(Graphics g,Rectangle r,int radius,Color color){
        using(var path=Round(r,Px(radius)))using(var brush=new SolidBrush(color))g.FillPath(brush,path);
    }
    void Label(Graphics g,string text,float x,float y,float w,float h,float fs,Color c,bool bold=false,bool right=false,bool center=false){
        using(var font=Face(fs,bold))TextRenderer.DrawText(g,text,font,Rect(x,y,w,h),c,TextFormatFlags.VerticalCenter|TextFormatFlags.NoPrefix|TextFormatFlags.NoPadding|TextFormatFlags.SingleLine|TextFormatFlags.EndEllipsis|(center?TextFormatFlags.HorizontalCenter:right?TextFormatFlags.Right:TextFormatFlags.Left));
    }
    protected override void OnPaint(PaintEventArgs e){
        var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;
        g.DrawIcon(Icon,Rect(24,17,36,36));Label(g,"拍贴",70,14,64,39,22,ink,true);
        Label(g,"2.1",126,21,46,27,13,secondary,true);
        Label(g,preview?"界面预览":"设备码   "+link.DeviceTag,197,19,197,33,12,secondary,false,true);
        Fill(g,Rect(24,70,472,127),19,ink);
        var tone=connected?bright:ColorOf("#DFEADC");
        using(var brush=new SolidBrush(tone))g.FillEllipse(brush,Rect(45,91,9,9));
        Label(g,connected?"手机热点已连接":link.Paused?"已暂停":"手机热点",63,83,200,24,13,tone,true);
        Label(g,"Ctrl + V",340,83,132,24,14,bright,true,true);
        Label(g,headline,44,111,428,38,24,Color.White,true);
        Label(g,hint,45,151,429,29,14,ColorOf("#DEEFE8"));
        Label(g,"最近图片",25,208,86,30,17,ink,true);
        Label(g,photos.Count+" / 10 张     "+FormatSize(photos.Used)+" / 16 MB",109,211,238,26,13,secondary);
        Label(g,"只存在内存中，点击缩略图可重新复制",25,238,318,23,12,secondary);
        if(photos.Count==0){
            Fill(g,Rect(24,271,472,173),16,Color.White);
            Fill(g,Rect(230,294,60,48),12,mint);
            using(var pen=new Pen(green,Px(2))){pen.LineJoin=LineJoin.Round;
                using(var path=Round(Rect(244,306,32,24),Px(4)))g.DrawPath(pen,path);
                g.DrawEllipse(pen,Rect(250,311,5,5));
                g.DrawLines(pen,new[]{new Point(Px(246),Px(327)),new Point(Px(255),Px(320)),new Point(Px(260),Px(324)),new Point(Px(268),Px(316)),new Point(Px(275),Px(323))});
            }
            Label(g,"还没有接收图片",24,351,472,27,16,ink,true,false,true);
            Label(g,"相机照片、快拍和选区会显示在这里",24,384,472,25,13,secondary,false,false,true);
        }else{
            for(int k=photos.Count;k<10;k++)Fill(g,Rect(24+(k%5)*96,271+(k/5)*90,88,83),10,ColorOf("#E6EEE9"));
        }
        Label(g,notice.Length>0?notice:"只清拍贴历史和当前由拍贴复制的图片，不动相册或已存文件。",24,571,472,24,12,notice.Length>0?green:secondary,notice.Length>0);
        Label(g,"关闭窗口后仍在托盘接收，右键托盘图标可以退出。",24,594,472,21,12,secondary);
    }
    sealed class Thumb:Button {
        readonly int slot;readonly Home home;
        bool over;
        internal Thumb(Home h,int index){
            home=h;slot=index;Cursor=Cursors.Hand;TabStop=true;FlatStyle=FlatStyle.Flat;
            FlatAppearance.BorderSize=0;BackColor=h.bg;DoubleBuffered=true;
        }
        protected override void OnMouseEnter(EventArgs e){over=true;Invalidate();base.OnMouseEnter(e);}
        protected override void OnMouseLeave(EventArgs e){over=false;Invalidate();base.OnMouseLeave(e);}
        protected override void OnPaint(PaintEventArgs e){
            var item=home.photos[slot];if(item==null)return;
            var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;g.InterpolationMode=InterpolationMode.HighQualityBicubic;g.Clear(home.bg);
            home.Fill(g,ClientRectangle,11,over||Focused?home.bright:Color.White);
            var b=item.Thumb;float z=Math.Min(home.Px(78)/(float)b.Width,home.Px(53)/(float)b.Height);
            int w=(int)(b.Width*z),h=(int)(b.Height*z);
            g.DrawImage(b,new Rectangle((Width-w)/2,home.Px(5)+(home.Px(53)-h)/2,Math.Max(1,w),Math.Max(1,h)));
            home.Label(g,over?"点击复制":Wire.Label(item.Kind)+" "+item.At.ToString("HH:mm"),1,59,86,21,11,home.ink,true,false,true);
        }
    }
}
