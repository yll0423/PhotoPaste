using System;
using System.Drawing;
using System.Windows.Forms;
using System.IO;
using System.Threading;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Reflection;
[assembly: AssemblyTitle("拍贴 • PhotoPaste")]
[assembly: AssemblyDescription("拍照到剪贴板、题目框选和热点互传")]
[assembly: AssemblyVersion("2.1.0.0")]
static class Program {
    [STAThread] static int Main(string[] args){
        Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
        using(var mutex=new Mutex(true,@"Local\PhotoPaste-Wlan-47561",out bool owner)){
            if(!owner){
                try{using(var e=EventWaitHandle.OpenExisting(@"Local\PhotoPaste-Show-47561"))e.Set();}catch{}
                return 0;
            }
            try{using(var home=new Home(args))Application.Run(home);}
            catch(Exception ex){try{File.WriteAllText(Receiver.PathHere("error.txt"),ex.GetType().Name);}catch{}return 1;}
        }
        return 0;
    }
}
sealed partial class Home:Form {
    readonly Receiver link=new Receiver();
    readonly Gallery photos=new Gallery();
    readonly PasteOnce paste=new PasteOnce();
    readonly NotifyIcon tray=new NotifyIcon();
    EventWaitHandle showEvent,quitEvent;
    readonly System.Windows.Forms.Timer timer=new System.Windows.Forms.Timer{Interval=420};
    readonly ToolStripMenuItem toggle=new ToolStripMenuItem();
    string headline="正在连接",hint="请稍候",notice="";
    DateTime noticeUntil;
    bool connected,exitNow,sending,inDialog;
    readonly bool preview;
    internal Home(string[] args,bool mock=false){
        preview=mock;
        Icon=Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        Text="拍贴  ·  PhotoPaste 2.1";
        StartPosition=FormStartPosition.CenterScreen;
        FormBorderStyle=FormBorderStyle.FixedSingle; MaximizeBox=false;AutoScaleMode=AutoScaleMode.None;
        BackColor=bg;DoubleBuffered=true;KeyPreview=true;
        LayOut();
        if(preview)return;
        showEvent=new EventWaitHandle(false,EventResetMode.AutoReset,@"Local\PhotoPaste-Show-47561");
        quitEvent=new EventWaitHandle(false,EventResetMode.AutoReset,@"Local\PhotoPaste-Quit-47561");
        var menu=new ContextMenuStrip();
        menu.Items.Add("打开拍贴",null,(s,e)=>Reveal());
        menu.Items.Add("一键清空图片",null,(s,e)=>ClearPhotos(true));
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("发送剪贴板到手机",null,(s,e)=>Share(false));
        menu.Items.Add("发送文件到手机…",null,(s,e)=>Share(true));
        toggle.Click+=(s,e)=>Toggle();toggle.Text="暂停接收";menu.Items.Add(toggle);
        menu.Items.Add("解除配对",null,(s,e)=>{
            if(MessageBox.Show(this,"解除当前手机的配对？请在手机停止同步后，也点页面底部的「解除配对」。","拍贴",MessageBoxButtons.YesNo,MessageBoxIcon.Question,MessageBoxDefaultButton.Button2)!=DialogResult.Yes)return;
            try{link.Forget();SetStatus("已解除配对","手机上点「开始同步」，重新核对配对码。",false);}
            catch(IOException){Banner("无法解除配对，请检查文件是否被占用。",true);}
            catch(UnauthorizedAccessException){Banner("无法写入配对目录。",true);}
        });
        menu.Items.Add("使用说明",null,(s,e)=>Help());
        menu.Items.Add(new ToolStripSeparator());menu.Items.Add("退出拍贴",null,(s,e)=>{exitNow=true;Close();});
        tray.Icon=Icon;tray.Text="拍贴 · 正在连接";tray.ContextMenuStrip=menu;tray.Visible=true;
        tray.MouseClick+=(s,e)=>{if(e.Button==MouseButtons.Left)Reveal();};
        timer.Tick+=(s,e)=>{
            if(quitEvent.WaitOne(0)){exitNow=true;Close();return;}
            if(showEvent.WaitOne(0))Reveal();
            if(paste.Armed){
                if(!paste.StillFocused()){paste.Disarm();Banner("已取消定点粘贴，仍可手动粘贴。",true);}
                SyncButtons();
            }
            if(notice.Length>0&&DateTime.UtcNow>noticeUntil){notice="";Invalidate();}
        };
        bool startHidden=Array.IndexOf(args,"--tray")>=0;
        link.Status=(a,b,c)=>Ui(()=>SetStatus(a,b,c));
        link.Incoming=(kind,data,epoch)=>(char)Invoke(new Func<char>(()=>Receive(kind,data,epoch)));
        link.ChooseFile=(name,size)=>(string)Invoke(new Func<string>(()=>Choose(name,size)));
        link.Sent=(kind,ok)=>Ui(()=>{
            sending=false;SyncButtons();
            Banner(ok?(kind==Wire.FileType?"文件已存入手机的「下载 / 拍贴」。":kind==Wire.Text?"文字已复制到手机。":"图片已复制到手机，可在支持图片的应用粘贴。"):"发送失败，请检查手机状态。",true);
        });
        link.CheckTag=code=>(bool)Invoke(new Func<bool>(()=>{
            Reveal();
            using(var dialog=new Form{Text="配对手机",StartPosition=FormStartPosition.CenterParent,ClientSize=new Size(425,188),
                FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false,ShowInTaskbar=false})
            using(var timeout=new System.Windows.Forms.Timer{Interval=95000}){
                var yes=new Button{Text="完全一致",DialogResult=DialogResult.Yes,Bounds=new Rectangle(286,135,112,36)};
                var no=new Button{Text="取消",DialogResult=DialogResult.No,Bounds=new Rectangle(168,135,108,36)};
                dialog.Controls.AddRange(new Control[]{
                    new Label{Text="核对手机和电脑上的四组字符",Bounds=new Rectangle(22,18,380,23)},
                    new Label{Text=code,Font=new Font("Consolas",19,FontStyle.Bold),Bounds=new Rectangle(22,47,395,42)},
                    new Label{Text="仅当两端完全一致时，才在手机和电脑上确认。",Bounds=new Rectangle(22,97,390,34)},no,yes});
                dialog.CancelButton=no;dialog.ActiveControl=no;
                timeout.Tick+=(s,e)=>dialog.DialogResult=DialogResult.Cancel;timeout.Start();
                return dialog.ShowDialog(this)==DialogResult.Yes;
            }
        }));
        Shown+=(s,e)=>{if(startHidden)Hide();timer.Start();link.Start();};
        Resize+=(s,e)=>{if(WindowState==FormWindowState.Minimized)Hide();};
    }
    void Help(){
        using(var stream=Assembly.GetExecutingAssembly().GetManifestResourceStream("guide.txt"))
        using(var reader=new StreamReader(stream))
        using(var dialog=new Form{Text="拍贴  ·  使用说明",Size=new Size(610,600),StartPosition=FormStartPosition.CenterParent}){
            dialog.Controls.Add(new TextBox{ReadOnly=true,Multiline=true,ScrollBars=ScrollBars.Vertical,
                Dock=DockStyle.Fill,BackColor=Color.White,Font=new Font("Microsoft YaHei UI",10),
                Text=reader.ReadToEnd().Replace("\r\n","\n").Replace("\n",Environment.NewLine),SelectionLength=0});
            dialog.ShowDialog(this);
        }
    }
    void Reveal(){Show();WindowState=FormWindowState.Normal;Activate();}
    void Ui(Action a){
        try{if(!IsDisposed&&IsHandleCreated&&!link.Closing)BeginInvoke((Action)(()=>{if(!link.Closing)a();}));}catch(InvalidOperationException){}
    }
    void SetStatus(string h,string t,bool c){
        if(link.Paused&&h!="设备码不匹配"){h="接收已暂停";t="暂停期间的照片不会补传。";c=false;}
        headline=h;hint=t;connected=c;
        if(!c){sending=false;paste.Enable(Handle,false);}
        if(!preview)tray.Text="拍贴 · "+h;
        SyncButtons();Invalidate();
    }
    void Banner(string message,bool balloon=false){
        notice=message;noticeUntil=DateTime.UtcNow.AddSeconds(6);Invalidate();
        if(balloon&&!Visible&&!preview)tray.ShowBalloonTip(2800,"拍贴",message,ToolTipIcon.Info);
    }
    void Toggle(){
        link.Interrupt(!link.Paused);SetStatus("等待手机开启","在手机上打开「拍贴」，点「开始同步」。",false);
    }
    bool ClearPhotos(bool show){
        int removed=photos.Count;
        link.Cleared();paste.Disarm();
        photos.Clear();
        var result=PhotoClipboard.ClearImage(Handle);
        if(result==PhotoClipboard.Cleared.Busy){
            Banner("历史已清，剪贴板正忙，请稍后再点一次。",true);
        }else{
            string info=result==PhotoClipboard.Cleared.Removed?"已清空历史和拍贴写入的剪贴板图片。":
                removed==0?"拍贴历史已空，剪贴板未改动。":"已清空 "+removed+" 张历史，其他剪贴板内容已保留。";
            Banner(info,show);
        }
        if(headline.Contains("复制")||headline.Contains("粘贴")||headline.Contains("测试成"))
            SetStatus(connected?"已连接，可以拍照":"等待手机开启",connected?"按 Ctrl + V 粘贴接下来收到的照片。":"手机打开「拍贴」，点「开始同步」。",connected);
        RefreshPhotos();
        // Defer collection until after local references from the UI event have been released.
        if(!preview)Ui(Gallery.Reclaim);
        return result!=PhotoClipboard.Cleared.Busy;
    }
    char Receive(int kind,byte[] bytes,int epoch){
        if(link.Paused||link.Closing)return 'N';
        if(kind==Wire.Clear)return ClearPhotos(false)?'K':'E';
        if(kind==Wire.Text){
            try{
                PhotoClipboard.Text(Handle,Wire.Utf8.GetString(bytes),()=>!link.Paused&&!link.Closing);
                SetStatus("文字已复制","按 Ctrl + V 粘贴文字，图片历史仍然保留。",true);return 'K';
            }catch{Banner("文字没有复制成功，请稍后重试。");return 'E';}
        }
        if(epoch!=link.Epoch)return 'N';
        bool test=kind==Wire.Test;
        PhotoEntry entry=null;
        try{
            entry=new PhotoEntry(kind,bytes);
            var size=PhotoClipboard.Copy(Handle,bytes,()=>!link.Paused&&!link.Closing&&epoch==link.Epoch);
            if(test){
                bool ok=false;
                if(size.Width==1040&&size.Height==640){
                    for(int n=0;n<12&&!ok;n++){
                        if(n>0)Thread.Sleep(35);ok=PhotoClipboard.VerifyTest(Handle);
                    }
                }
                if(!ok){SetStatus("测试未通过","请再次发送测试图。",false);return 'E';}
            }
            photos.Add(entry);entry=null;RefreshPhotos();notice="";
            bool armed=!test&&paste.Armed;
            bool pasted=armed&&paste.TryPaste(Handle);
            if(test)SetStatus("热点测试成功","测试图已复制。手机点「开始同步」即可拍照。",false);
            else SetStatus(pasted?"已尝试粘贴":Wire.Label(kind)+"图片已复制",
                 armed?(pasted?"请在目标窗口确认，拍贴不会按回车。":"窗口或剪贴板已变化，请手动粘贴。"):
                 DateTime.Now.ToString("HH:mm:ss")+"    ·    "+size.Width+" × "+size.Height+"    ·    按 Ctrl + V 粘贴",true);
            return 'K';
        }catch(OperationCanceledException){return 'N';}
        catch(Exception ex){
            link.Note("CLIPBOARD_ERROR "+ex.GetType().Name);
            Banner("剪贴板正忙或图片无效，请重试。",true);return 'E';
        }finally{entry?.Dispose();}
    }
    void CopyOld(int index){
        var entry=photos[index];if(entry==null)return;
        try{
            paste.Disarm();
            PhotoClipboard.Copy(Handle,entry.Bytes,()=>!link.Closing);
            Banner("已复制 "+entry.At.ToString("HH:mm:ss")+" 的"+Wire.Label(entry.Kind)+"图片，可按 Ctrl + V 粘贴。");
            SyncButtons();if(!preview)Ui(Gallery.Reclaim);
        }catch{Banner("复制未完成，请再点一次。");}
    }
    string Choose(string name,int n){
        if(link.Closing||link.Paused||inDialog)return null;
        inDialog=true;paste.Disarm();Reveal();
        var start=DateTime.UtcNow;
        try{
            using(var dialog=new SaveFileDialog{Title="接收手机文件  ·  "+FormatSize(n)+"  ·  请在两分钟内选择新文件名",FileName=name,
                Filter="所有文件 (*.*)|*.*",RestoreDirectory=true,OverwritePrompt=false,AddExtension=false,ValidateNames=true,CheckPathExists=true}){
                if(dialog.ShowDialog(this)!=DialogResult.OK)return null;
                if(File.Exists(dialog.FileName)||Directory.Exists(dialog.FileName)){
                    Banner("同名文件已存在，已取消。请换个名字再收。");return null;
                }
                if((DateTime.UtcNow-start).TotalSeconds>119||!link.Ready||link.Closing||link.Paused){Banner("选择已超时，请重新发送。");return null;}
                Banner("正在接收文件…");return dialog.FileName;
            }
        }catch{return null;}finally{inDialog=false;}
    }
    void Share(bool file){
        if(!link.Ready||!connected){Banner("请先在手机上点「开始同步」。",true);return;}
        if(sending||inDialog){Banner("请等上一项传输结束。",true);return;}
        Outgoing packet=null;
        try{
            if(file){
                inDialog=true;paste.Disarm();Reveal();
                using(var dialog=new OpenFileDialog{Title="选择发到手机的文件  ·  最高 100 MB",Filter="所有文件 (*.*)|*.*",RestoreDirectory=true,Multiselect=false,CheckFileExists=true}){
                    if(dialog.ShowDialog(this)!=DialogResult.OK)return;
                    packet=new Outgoing(dialog.FileName);
                }
            }else packet=PhotoClipboard.ReadForPhone(Handle);
            int kind=packet.Kind;
            if(!link.Queue(packet)){Banner("电脑尚未连接，或有传输正在进行。",true);return;}
            packet=null;sending=true;SyncButtons();Banner("正在发送"+(kind==Wire.FileType?"文件":kind==Wire.Text?"文字":"图片")+"到手机…");
        }catch(InvalidDataException e){Banner(e.Message,true);}
        catch{Banner(file?"无法读取该文件。":"请先复制一张图片或一段文字。",true);}
        finally{packet?.Dispose();inDialog=false;}
    }
    void ConfigurePaste(){
        if(!connected){Banner("连接后可启用定点粘贴。");return;}
        if(paste.Enabled){paste.Enable(Handle,false);SyncButtons();Banner("定点粘贴已关闭。");return;}
        if(MessageBox.Show(this,"开启后，在目标输入框内按 Ctrl + Alt + F8，为下一张图启用一次自动粘贴。\n\n请保持输入框不变，60 秒或切换窗口后取消。同一应用内切换标签或聊天可能无法识别。仅模拟 Ctrl + V，不会按回车。\n\n本次连接启用这个快捷键吗？","定点粘贴 · 默认关闭",MessageBoxButtons.YesNo,MessageBoxIcon.Question,MessageBoxDefaultButton.Button2)!=DialogResult.Yes)return;
        if(!connected)return;
        if(!paste.Enable(Handle,true)){Banner("快捷键已被其他程序占用。");return;}
        SyncButtons();Banner("请在目标输入框按 Ctrl + Alt + F8，然后再拍。");Hide();
    }
    protected override void WndProc(ref Message m){
        if(m.Msg==0x0312&&m.WParam.ToInt32()==PasteOnce.Id){
            if(paste.Armed){paste.Disarm();Banner("已取消这次粘贴。",true);}
            else if(connected&&paste.Arm())Banner("已就绪，60 秒内下一张图会粘贴到当前窗口。",true);
            else Banner("请先点进目标窗口的输入框。",true);
            SyncButtons();return;
        }
        base.WndProc(ref m);
    }
    protected override void OnFormClosing(FormClosingEventArgs e){
        if(!exitNow&&!preview&&e.CloseReason==CloseReason.UserClosing){e.Cancel=true;Hide();return;}
        link.Quit();paste.Enable(Handle,false);timer.Stop();tray.Visible=false;tray.Dispose();photos.Dispose();showEvent?.Dispose();quitEvent?.Dispose();base.OnFormClosing(e);
    }
}
