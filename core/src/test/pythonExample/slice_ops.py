# slice_ops.py
#
# Slices with bounds that are not constants. In CPython 3.15,
# x[i:j] compiles to BINARY_SLICE, x[i:j] = v to STORE_SLICE, and
# x[i:j:k] and del x[i:j] to BUILD_SLICE (then BINARY_OP NB_SUBSCR
# or DELETE_SUBSCR).

i = 1
j = 4
k = 2
n = None

a = [1, 2, 3, 4, 5, 6]
t = (10, 20, 30, 40, 50, 60)
s = "hello world"

# BINARY_SLICE
a_ij = a[i:j]
t_ij = t[i:j]
s_ij = s[i:j]
a_i_ = a[i:]
t__j = t[:j]
s_n_n = s[n:n]

# BUILD_SLICE 3, BINARY_OP NB_SUBSCR
a_ijk = a[i:j:k]
t__k = t[::k]
s_neg = s[j:n:-k]

# STORE_SLICE
b = [0, 1, 2, 3, 4, 5]
b[i:j] = [7, 8]
c = [0, 1, 2, 3, 4, 5]
c[j:] = t[:k]

# BUILD_SLICE 2, DELETE_SUBSCR
d = [0, 1, 2, 3, 4, 5]
del d[i:j]

# BUILD_SLICE 3, STORE_SUBSCR and DELETE_SUBSCR
e = [0, 1, 2, 3, 4, 5]
e[::k] = [9, 9, 9]
f = [0, 1, 2, 3, 4, 5]
del f[i::k]
