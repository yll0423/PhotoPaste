using System;
using System.Runtime.InteropServices;
using System.Windows.Forms;

internal sealed class PasteOnce {
    [StructLayout(LayoutKind.Sequential)]
    struct Gui {
        public int cb,flags; public IntPtr active,focus,capture,menu,move,caret;
        public int left,top,right,bottom;
    }
    [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] static extern bool GetGUIThreadInfo(uint thread,ref Gui state);
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr hwnd,out uint pid);
    [DllImport("user32.dll")] static extern bool RegisterHotKey(IntPtr h,int id,uint mods,uint key);
    [DllImport("user32.dll")] static extern bool UnregisterHotKey(IntPtr h,int id);
    [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
    [DllImport("user32.dll")] static extern bool IsIconic(IntPtr h);
    [DllImport("user32.dll")] static extern IntPtr GetShellWindow();
    [DllImport("user32.dll")] static extern IntPtr GetDesktopWindow();
    internal const int Id=0x5050;
    internal bool Enabled{get;private set;}
    IntPtr window,focus;
    uint process;
    DateTime until;
    internal bool Armed=>window!=IntPtr.Zero;
    internal int Seconds=>Math.Max(0,(int)Math.Ceiling((until-DateTime.UtcNow).TotalSeconds));
    internal bool Enable(IntPtr owner,bool on){
        if(on==Enabled)return true;
        if(on&&!RegisterHotKey(owner,Id,0x4003,(uint)Keys.F8))return false;
        if(!on){Disarm();UnregisterHotKey(owner,Id);}
        Enabled=on;return true;
    }
    internal void Disarm(){window=focus=IntPtr.Zero;process=0;}
    static bool Current(out IntPtr w,out IntPtr f,out uint pid){
        w=GetForegroundWindow();f=IntPtr.Zero;pid=0;
        if(w==IntPtr.Zero||IsIconic(w)||!IsWindowVisible(w)||w==GetShellWindow()||w==GetDesktopWindow())return false;
        var st=new Gui{cb=Marshal.SizeOf(typeof(Gui))};
        uint thread=GetWindowThreadProcessId(w,out pid);
        if(pid==0||pid==System.Diagnostics.Process.GetCurrentProcess().Id||thread==0||!GetGUIThreadInfo(thread,ref st)||st.focus==IntPtr.Zero)return false;
        f=st.focus;return true;
    }
    internal bool Arm(){
        Disarm();
        if(!Enabled||!Current(out var w,out var f,out var p))return false;
        window=w;focus=f;process=p;until=DateTime.UtcNow.AddMinutes(1);return true;
    }
    internal bool StillFocused(){
        return Armed&&Seconds>0&&Current(out var w,out var f,out var pid)&&window==w&&focus==f&&pid==process;
    }
    internal bool TryPaste(IntPtr owner){
        try{
            if(!Armed||!Enabled||Control.ModifierKeys!=Keys.None||!PhotoClipboard.Owns(owner)||
                PhotoClipboard.Recorded!=PhotoClipboard.GetClipboardSequenceNumber()||!StillFocused())return false;
            // One explicit Ctrl+V; no Enter, no focus change, no retry.
            SendKeys.SendWait("^v");return true;
        }catch{return false;}finally{Disarm();}
    }
}
