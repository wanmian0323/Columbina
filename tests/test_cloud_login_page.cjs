/* Anonymous smoke check only: no user account, login action, wallet or credential access. */
const {chromium}=require('playwright');
const fs=require('node:fs'),path=require('node:path');
const out=path.resolve(__dirname,'../.build/verification');
(async()=>{
 const browser=await chromium.launch({executablePath:'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',headless:true});
 try{
   const page=await browser.newPage({viewport:{width:1100,height:800},
     userAgent:'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36'});
   const blocked=new Set();
   await page.route('**/*',async route=>{
     const u=new URL(route.request().url()),h=u.hostname;
     const allowed=u.protocol==='https:'&&['mihoyo.com','miyoushe.com','hoyoverse.com','hoyolab.com','geetest.com','geetest.cn'].some(d=>h===d||h.endsWith('.'+d));
     if(allowed||['data:','about:'].includes(u.protocol))await route.continue();
     else{blocked.add(h);await route.abort();}
   });
   await page.goto('https://ys.mihoyo.com/cloud/#/',{waitUntil:'domcontentloaded',timeout:30000});
   const loginFrame=page.locator('#mihoyo-login-platform-iframe');
   try{await loginFrame.waitFor({state:'visible',timeout:10000});}
   catch(_){
     // If the official page has not opened its automatic login gate yet.
     await page.getByText('开始游戏',{exact:true}).first().click({timeout:10000});
   }
   let visible=true;
   try{await page.frameLocator('#mihoyo-login-platform-iframe').getByText('登录',{exact:false}).first().waitFor({state:'visible',timeout:15000});}
   catch(_){visible=false;}
   const report={anonymous_page_loaded:true,login_control_visible:visible,
     blocked_hosts:[...blocked],authenticated:false,android_webview_device_tested:false,
     page_title:await page.title(),login_frame_official:await loginFrame.getAttribute('src').then(s=>new URL(s).hostname==='user.mihoyo.com')};
   await page.screenshot({path:path.join(out,'cloud-official-anonymous.png'),fullPage:true});
   fs.writeFileSync(path.join(out,'cloud-public-page.json'),JSON.stringify(report,null,2));
   console.log(JSON.stringify(report));
   if(!visible)process.exitCode=1;
 }finally{await browser.close();}
})().catch(e=>{console.error(e.message);process.exitCode=1;});
