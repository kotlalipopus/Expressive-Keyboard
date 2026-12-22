from pathlib import Path
import requests, concurrent.futures, json, time, gzip
BASE="https://huggingface.co/datasets/futo-org/swipe.futo.org/resolve/main/"
def get(data):
    file,start,count=data
    d=Path('build/real/data')
    d.mkdir(exist_ok=True,parents=True)
    dst=d/(file.split('/')[-1]+'.'+str(start)+'.gz')
    if dst.exists():return
    for attempt in range(3):
        try:
            url=BASE+file
            h={'Range':f'bytes={start}-{start+count-1}'}
            with requests.get(url,headers=h,timeout=40,stream=True) as r:
                if r.status_code not in (200,206) or (start and r.status_code!=206) or (r.status_code==206 and int(r.headers['Content-Range'].split()[1].split('-')[0])!=start):
                    print(file,start,r.status_code,r.headers.get('Content-Range'),flush=True);continue
                n=0
                temp=dst.with_suffix('.tmp')
                with gzip.open(temp,'wt',compresslevel=2,encoding='utf-8') as out:
                    size=0
                    for l in r.iter_lines(chunk_size=65536):
                        size+=len(l)+1
                        if size>count:break
                        try:
                            x=json.loads(l)
                            if 'word' not in x or 'data' not in x:continue
                            if x.get('potentially_invalid_sentence'):continue
                            t=x['data'][0]['t']
                            pts=[[round(p['x'],5),round(p['y'],5),round(p['t']-t,1)] for p in x['data']]
                            out.write(json.dumps([x['word'],x['canvas_height']/x['canvas_width'],pts],separators=(',',':'))+'\n')
                            n+=1
                        except (ValueError,TypeError,KeyError,IndexError):continue
                if n>0:
                    temp.replace(dst)
                    print(file,start,'samples',n,flush=True)
                    return
        except Exception as e: print(file,start,type(e).__name__,flush=True)
        time.sleep(2)
    raise RuntimeError(f'Missing sample {file}:{start}')
if __name__=='__main__':
    path=Path('build/real/layout')
    path.parent.mkdir(parents=True,exist_ok=True)
    layout=requests.get(BASE+'swipe-5/layouts/qwerty.json',timeout=40)
    layout.raise_for_status()
    path.write_bytes(layout.content)
    jobs=[(f+'.jsonl',0,8*1024**2) for f in ['test','dev']]+[('train.jsonl',i*310000000,16*1024**2) for i in range(14)]
    with concurrent.futures.ThreadPoolExecutor(4) as exe:list(exe.map(get,jobs))