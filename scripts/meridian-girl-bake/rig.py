import numpy as np
from glb import *
def qmat(q):
  x,y,z,w=q
  return np.array([[1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w)],[2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w)],[2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)]])
def local(n,extra=None):
  M=np.eye(4)
  if 'matrix' in n: return np.array(n['matrix']).reshape(4,4).T
  R=qmat(n.get('rotation',[0,0,0,1])); S=np.diag(n.get('scale',[1,1,1]))
  M[:3,:3]=R@S; M[:3,3]=n.get('translation',[0,0,0])
  if extra is not None: M=M@extra
  return M
def globals_(j,extra={}):
  par={}
  for i,n in enumerate(j['nodes']):
    for c in n.get('children',[]): par[c]=i
  G=[None]*len(j['nodes'])
  def g(i):
    if G[i] is None:
      L=local(j['nodes'][i],extra.get(i))
      G[i]=L if i not in par else g(par[i])@L
    return G[i]
  for i in range(len(j['nodes'])): g(i)
  return G
